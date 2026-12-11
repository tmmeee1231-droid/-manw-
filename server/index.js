import 'dotenv/config';
import express from 'express';
import helmet from 'helmet';
import cors from 'cors';
import rateLimit from 'express-rate-limit';
import bcrypt from 'bcryptjs';
import jwt from 'jsonwebtoken';
import pg from 'pg';
import { createHash, randomInt } from 'node:crypto';
import { WebSocketServer } from 'ws';

const { Pool } = pg;
const app = express();
const pool = new Pool({ connectionString: process.env.DATABASE_URL, ssl: process.env.NODE_ENV === 'production' ? { rejectUnauthorized: false } : undefined });
const JWT_SECRET = process.env.JWT_SECRET;
if (!JWT_SECRET || JWT_SECRET.length < 32) throw new Error('JWT_SECRET must be at least 32 characters.');
app.use(helmet());
app.use(cors({ origin: (process.env.CORS_ORIGIN || '').split(',').filter(Boolean), credentials: false }));
app.use(express.json({ limit: '32kb' }));
app.use('/api', rateLimit({ windowMs: 60_000, limit: 90, standardHeaders: true, legacyHeaders: false }));
const hash = s => createHash('sha256').update(s).digest('hex');
const tokenFor = user => jwt.sign({ sub: user.id }, JWT_SECRET, { expiresIn: '12h', issuer: 'killua-api' });
async function auth(req,res,next) {
 try { const raw=(req.headers.authorization||'').replace(/^Bearer\s+/i,''); const p=jwt.verify(raw,JWT_SECRET,{issuer:'killua-api'}); const q=await pool.query('SELECT id,email FROM users WHERE id=$1',[p.sub]); if(!q.rowCount) return res.status(401).json({error:'Unauthorized'}); req.user=q.rows[0]; next(); }
 catch { res.status(401).json({error:'Unauthorized'}); }
}
app.get('/health', async (_req,res)=>{ try { await pool.query('SELECT 1'); res.json({ok:true,service:'KILLUA API'}); } catch { res.status(503).json({ok:false}); } });
app.post('/api/register', async (req,res)=>{ const email=String(req.body.email||'').trim().toLowerCase(); const password=String(req.body.password||''); if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||password.length<12) return res.status(400).json({error:'Valid email and password of at least 12 characters required.'}); try { const h=await bcrypt.hash(password,12); const q=await pool.query('INSERT INTO users(email,password_hash) VALUES($1,$2) RETURNING id,email',[email,h]); res.status(201).json({token:tokenFor(q.rows[0]),user:q.rows[0]}); } catch(e) { res.status(e.code==='23505'?409:500).json({error:e.code==='23505'?'Account already exists':'Registration failed'}); } });
app.post('/api/login', async (req,res)=>{ const email=String(req.body.email||'').trim().toLowerCase(); const q=await pool.query('SELECT id,email,password_hash FROM users WHERE email=$1',[email]); if(!q.rowCount||!await bcrypt.compare(String(req.body.password||''),q.rows[0].password_hash)) return res.status(401).json({error:'Invalid credentials'}); const u=q.rows[0]; res.json({token:tokenFor(u),user:{id:u.id,email:u.email}}); });
app.get('/api/devices',auth,async(req,res)=>{ const q=await pool.query('SELECT id,label,platform,approved_at,last_seen_at FROM devices WHERE owner_id=$1 ORDER BY created_at DESC',[req.user.id]); res.json({devices:q.rows}); });
app.post('/api/pair-codes',auth,async(req,res)=>{ const code=String(randomInt(100000,1000000)); await pool.query('DELETE FROM pairing_codes WHERE owner_id=$1 OR expires_at<now()',[req.user.id]); await pool.query('INSERT INTO pairing_codes(code_hash,owner_id,expires_at) VALUES($1,$2,now()+interval \'5 minutes\')',[hash(code),req.user.id]); res.status(201).json({code,expiresInSeconds:300,note:'Share only with a device you own or are authorized to administer.'}); });
app.post('/api/pair',async(req,res)=>{ const code=String(req.body.code||''); const label=String(req.body.label||'Android device').slice(0,80); if(!/^\d{6}$/.test(code)) return res.status(400).json({error:'Invalid code'}); const q=await pool.query('UPDATE pairing_codes SET consumed_at=now() WHERE code_hash=$1 AND consumed_at IS NULL AND expires_at>now() RETURNING owner_id',[hash(code)]); if(!q.rowCount) return res.status(400).json({error:'Code expired or invalid'}); const d=await pool.query('INSERT INTO devices(owner_id,label,approved_at) VALUES($1,$2,NULL) RETURNING id,label',[q.rows[0].owner_id,label]); res.status(202).json({device:d.rows[0],status:'awaiting_owner_approval',message:'The owner must approve this device from the dashboard before any session can start.'}); });
app.post('/api/devices/:id/approve',auth,async(req,res)=>{ const q=await pool.query('UPDATE devices SET approved_at=now() WHERE id=$1 AND owner_id=$2 RETURNING id,label',[req.params.id,req.user.id]); if(!q.rowCount) return res.status(404).json({error:'Device not found'}); res.json({device:q.rows[0],approved:true}); });
app.post('/api/sessions/:deviceId/start',auth,async(req,res)=>{ const d=await pool.query('SELECT id FROM devices WHERE id=$1 AND owner_id=$2 AND approved_at IS NOT NULL',[req.params.deviceId,req.user.id]); if(!d.rowCount) return res.status(403).json({error:'Device must be approved first'}); const consent=req.body.deviceConsent===true; if(!consent) return res.status(403).json({error:'The device user must explicitly consent on the device itself.'}); const s=await pool.query('INSERT INTO sessions(owner_id,device_id,consented_at) VALUES($1,$2,now()) RETURNING id,started_at',[req.user.id,req.params.deviceId]); res.status(201).json({session:s.rows[0],status:'active'}); });
app.post('/api/sessions/:id/end',auth,async(req,res)=>{ const q=await pool.query('UPDATE sessions SET ended_at=now() WHERE id=$1 AND owner_id=$2 AND ended_at IS NULL RETURNING id',[req.params.id,req.user.id]); if(!q.rowCount) return res.status(404).json({error:'Active session not found'}); res.json({ended:true}); });
app.get('/api/sessions',auth,async(req,res)=>{ const q=await pool.query('SELECT s.id,s.device_id,d.label,s.started_at,s.ended_at FROM sessions s JOIN devices d ON d.id=s.device_id WHERE s.owner_id=$1 ORDER BY s.started_at DESC LIMIT 50',[req.user.id]); res.json({sessions:q.rows}); });
const server=app.listen(process.env.PORT||8080,()=>console.log('KILLUA API listening'));
const wss=new WebSocketServer({server,path:'/signal'});
wss.on('connection',(ws,req)=>{ let claims; try { const u=new URL(req.url,'http://localhost'); claims=jwt.verify(u.searchParams.get('token')||'',JWT_SECRET,{issuer:'killua-api'}); } catch { ws.close(1008,'Unauthorized'); return; }
 ws.on('message',async raw=>{ try { const m=JSON.parse(raw.toString()); if(!['heartbeat','session-ended'].includes(m.type)) return ws.send(JSON.stringify({error:'Unsupported signal'})); if(m.type==='heartbeat') await pool.query('UPDATE devices SET last_seen_at=now() WHERE owner_id=$1 AND id=$2 AND approved_at IS NOT NULL',[claims.sub,m.deviceId]); if(m.type==='session-ended') await pool.query('UPDATE sessions SET ended_at=now() WHERE owner_id=$1 AND id=$2 AND ended_at IS NULL',[claims.sub,m.sessionId]); } catch { ws.send(JSON.stringify({error:'Invalid message'})); } });
});
process.on('SIGTERM',async()=>{wss.close();server.close();await pool.end();});
