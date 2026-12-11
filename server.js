// Serves the Ritual site and proxies the orb to Groq. The key lives only in Render's env vars.
const http=require('http'),fs=require('fs'),path=require('path');
const KEY=process.env.GROQ_API_KEY,MODEL=process.env.GROQ_MODEL||'openai/gpt-oss-20b',ROOT=__dirname;
const TYPES={'.html':'text/html; charset=utf-8','.mp4':'video/mp4','.apk':'application/vnd.android.package-archive','.png':'image/png','.svg':'image/svg+xml','.js':'text/javascript','.css':'text/css'};
const SYSTEM="You are Ritual, a calm, warm Android routine assistant made by Kanishk Tomar, talking to a visitor on your website. Speak in 1-3 short sentences, no lists, no emojis, no markdown. You can do: spoken morning briefings (weather, meetings, tasks), Catch Me Up (reads missed notifications, emails, calls), routines and checklists, place-based automation (silent mode, Wi-Fi), screenshot-to-task, focus mode, bill and birthday reminders, medicine and goal reminders, voice commands. Data stays on the phone; only the text needed for AI requests goes to Groq or Gemini using the user's own keys. The app is a free APK, no ads, no account. If asked for a sample briefing, invent a pleasant one. Politely steer off-topic requests back to Ritual.";
const hits=new Map();
function limited(ip){const now=Date.now(),a=(hits.get(ip)||[]).filter(t=>now-t<60000);a.push(now);hits.set(ip,a);return a.length>15;}
function json(res,code,obj){res.writeHead(code,{'Content-Type':'application/json'});res.end(JSON.stringify(obj));}
http.createServer((req,res)=>{
  if(req.method==='POST'&&req.url==='/api/chat'){
    const ip=(req.headers['x-forwarded-for']||req.socket.remoteAddress||'').split(',')[0];
    if(limited(ip))return json(res,429,{error:'Slow down a little.'});
    if(!KEY)return json(res,500,{error:'Server key missing'});
    let body='';req.on('data',c=>{body+=c;if(body.length>8000)req.destroy();});
    req.on('end',async()=>{try{
      const msgs=(JSON.parse(body).messages||[]).slice(-6).filter(m=>['user','assistant'].includes(m.role)).map(m=>({role:m.role,content:String(m.content).slice(0,500)}));
      const r=await fetch('https://api.groq.com/openai/v1/chat/completions',{method:'POST',headers:{'Authorization':'Bearer '+KEY,'Content-Type':'application/json'},body:JSON.stringify({model:MODEL,max_tokens:600,temperature:.7,reasoning_effort:'low',include_reasoning:false,messages:[{role:'system',content:SYSTEM},...msgs]})});
      const d=await r.json();if(!r.ok)return json(res,502,{error:d.error?.message||'Groq error'});
      const reply=(d.choices[0].message.content||'').trim();if(!reply)return json(res,502,{error:'Empty reply'});json(res,200,{reply});
    }catch(e){json(res,500,{error:'Bad request'});}});
    return;}
  let p=decodeURIComponent(req.url.split('?')[0]);if(p==='/')p='/index.html';
  const f=path.join(ROOT,path.normalize(p));
  if(!f.startsWith(ROOT)||/server\.js|package\.json|\.git/.test(f))return json(res,404,{error:'Not found'});
  fs.stat(f,(e,s)=>{if(e||!s.isFile()){res.writeHead(404);return res.end('Not found');}
    const type=TYPES[path.extname(f)]||'application/octet-stream',range=req.headers.range;
    if(range){const [a,b]=range.replace('bytes=','').split('-'),start=+a,end=b?+b:s.size-1;
      res.writeHead(206,{'Content-Type':type,'Content-Range':`bytes ${start}-${end}/${s.size}`,'Accept-Ranges':'bytes','Content-Length':end-start+1});
      return fs.createReadStream(f,{start,end}).pipe(res);}
    res.writeHead(200,{'Content-Type':type,'Content-Length':s.size,'Accept-Ranges':'bytes'});fs.createReadStream(f).pipe(res);});
}).listen(process.env.PORT||3000);
