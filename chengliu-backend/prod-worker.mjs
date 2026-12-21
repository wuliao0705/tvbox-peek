// 澄流助手后端生产版：单 Worker + 单 Durable Object（hibernatable WS）。
// 协议与原型 src/server.mjs / App AssistantLink.kt 对齐。
// 助手侧验签：Ed25519 非对称，公钥硬编码（公开无害），私钥只在助手本地，不需 CF secret。
import { DurableObject } from 'cloudflare:workers';
const ASSISTANT_PUBKEY_B64URL='YtVQ9MILNM81nkvp6jLGXGM5JdLkiTS-mv_vAP_zXus';
const b64urlDecode=s=>{s=s.replace(/-/g,'+').replace(/_/g,'/');while(s.length%4)s+='=';return Uint8Array.from(atob(s),c=>c.charCodeAt(0));};
const PROTOCOLS=['ss','vmess','vless','trojan','hysteria2','tuic','wireguard','openvpn','socks','http'];
const TIERS={'nodes.push':'safe','nodes.import_subscription':'safe','nodes.dedupe':'safe','nodes.rename':'safe','nodes.group':'safe','nodes.reorder':'safe','nodes.mark_dead':'safe','nodes.restore':'safe','nodes.clean_dead':'sensitive','nodes.delete':'sensitive','nodes.delete_all':'sensitive','node.switch':'sensitive','proxy.on':'safe','proxy.off':'sensitive','speedtest.all':'safe','speedtest.select_best':'safe','rules.update':'sensitive','per_app.update':'sensitive','dns.update':'sensitive','tun.update':'sensitive','auto_repair.enable':'safe','status.query':'safe','diagnostics.request':'safe'};
const enc=new TextEncoder();
const hex=buf=>[...new Uint8Array(buf)].map(b=>b.toString(16).padStart(2,'0')).join('');
async function sha256(s){return hex(await crypto.subtle.digest('SHA-256',enc.encode(String(s))));}
function rand(n=32){const a=new Uint8Array(n);crypto.getRandomValues(a);return btoa(String.fromCharCode(...a)).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');}
const newId=p=>`${p}_${crypto.randomUUID()}`;
const now=()=>new Date().toISOString();
const json=(code,obj)=>new Response(JSON.stringify(obj),{status:code,headers:{'content-type':'application/json'}});
const publicNode=n=>{const{config,configEnc,...r}=n;return{...r,hasConfig:!!config,hasConfigEnc:!!configEnc};};

export class ChengliuDO2 extends DurableObject{
  constructor(ctx,env){super(ctx,env);this.s=null;}
  async load(){ if(!this.s) this.s=(await this.ctx.storage.get('s'))||{pairCodes:{},devices:{},nonces:{},receipts:[]}; return this.s; }
  async save(){ await this.ctx.storage.put('s',this.s); }
  async verifyAssistant(raw,req){
    const ts=req.headers.get('x-ts'),nonce=req.headers.get('x-nonce'),sig=req.headers.get('x-signature');
    if(!ts||!nonce||!sig) return 'missing_signature';
    if(Math.abs(Date.now()-Number(ts))>5*60*1000) return 'timestamp_out_of_window';
    const s=await this.load();
    if(s.nonces[nonce]) return 'replay_nonce';
    let ok=false;
    try{
      const key=await crypto.subtle.importKey('raw',b64urlDecode(ASSISTANT_PUBKEY_B64URL),{name:'Ed25519'},false,['verify']);
      ok=await crypto.subtle.verify('Ed25519',key,b64urlDecode(String(sig)),enc.encode(`${ts}.${nonce}.${raw}`));
    }catch{ ok=false; }
    if(!ok) return 'bad_signature';
    s.nonces[nonce]=Date.now();
    for(const k of Object.keys(s.nonces)) if(Date.now()-s.nonces[k]>10*60*1000) delete s.nonces[k];
    return null;
  }
  async deviceByToken(token){ if(!token) return null; const h=await sha256(token); const s=await this.load();
    for(const d of Object.values(s.devices)) if(d.tokenHash===h&&!d.revoked) return d; return null; }
  enqueue(device,type,payload){
    const msg={msgId:newId('msg'),seq:++device.seq,type,payload,createdAt:now(),acked:false};
    device.queue.push(msg); if(device.queue.length>500) device.queue=device.queue.slice(-500);
    for(const ws of this.ctx.getWebSockets()){ try{ if(ws.deserializeAttachment()?.deviceId===device.id) ws.send(JSON.stringify(msg)); }catch{} }
    return msg;
  }
  online(device){ return this.ctx.getWebSockets().some(ws=>{try{return ws.deserializeAttachment()?.deviceId===device.id;}catch{return false;}}); }
  async normalize(input,sourceDefault){
    const protocol=String(input?.protocol||'').toLowerCase();
    if(!PROTOCOLS.includes(protocol)) throw new Error('bad_protocol:'+protocol);
    const source=input.source||sourceDefault;
    const hasPlain=typeof input.config==='string'&&input.config.length>0;
    const hasEnc=input.configEnc&&typeof input.configEnc==='object';
    if(!hasPlain&&!hasEnc) throw new Error('missing_config');
    if(source==='user_imported'&&hasPlain) throw new Error('user_imported_must_be_encrypted');
    const configHash=input.configHash||(hasPlain?await sha256(protocol+'|'+input.config.trim()):null);
    if(!configHash) throw new Error('missing_config_hash');
    return {id:input.id||newId('node'),source,protocol,country:(input.country||'ZZ').toUpperCase().slice(0,2),
      name:String(input.name||protocol).slice(0,80),group:String(input.group||'default').slice(0,40),
      order:Number.isFinite(input.order)?input.order:0,...(hasPlain?{config:input.config}:{}),
      ...(hasEnc?{configEnc:input.configEnc}:{}),configHash,createdAt:input.createdAt||now(),
      expiresAt:input.expiresAt||null,health:input.health||'unknown',consecutiveFails:0,deletedAt:null};
  }
  async addNodes(device,inputs,source){
    const added=[],skipped=[]; const hashes=new Set(Object.values(device.nodes).filter(n=>!n.deletedAt).map(n=>n.configHash));
    for(const input of inputs||[]){ const node=await this.normalize(input,source);
      if(hashes.has(node.configHash)){skipped.push({name:node.name,reason:'duplicate'});continue;}
      hashes.add(node.configHash); device.nodes[node.id]=node; added.push(node); }
    return{added,skipped};
  }
  applyMirror(device,cmd){ const p=cmd.params||{}; const nodes=device.nodes;
    const trash=ids=>{for(const id of ids){const n=nodes[id];if(n&&!n.deletedAt)n.deletedAt=now();}};
    switch(cmd.type){
      case 'nodes.rename': if(nodes[p.nodeId])nodes[p.nodeId].name=String(p.name).slice(0,80); break;
      case 'nodes.group': if(nodes[p.nodeId])nodes[p.nodeId].group=String(p.group).slice(0,40); break;
      case 'nodes.reorder': (p.order||[]).forEach((id,i)=>{if(nodes[id])nodes[id].order=i;}); break;
      case 'nodes.mark_dead': if(nodes[p.nodeId])nodes[p.nodeId].health='dead'; break;
      case 'nodes.delete': trash([p.nodeId]); break;
      case 'nodes.clean_dead': trash(Object.values(nodes).filter(n=>n.health==='dead'&&!n.deletedAt).map(n=>n.id)); break;
      case 'nodes.restore': if(nodes[p.nodeId])nodes[p.nodeId].deletedAt=null; break;
      case 'nodes.delete_all': trash(Object.keys(nodes)); break;
      case 'nodes.dedupe': {const seen=new Set();for(const n of Object.values(nodes)){if(n.deletedAt)continue;
        if(seen.has(n.configHash))n.deletedAt=now();else seen.add(n.configHash);}break;}
    } }
  async fetch(req){
    try{ return await this.fetchInner(req); }
    catch(e){ return json(500,{error:'do_exception',detail:String(e&&e.message||e),stack:String(e&&e.stack||'').split('\n').slice(0,4)}); }
  }
  async fetchInner(req){
    const url=new URL(req.url);
    if(req.method==='GET'&&url.pathname==='/health'){
      let devices=null,storageError=null;
      try{ const s=await this.load(); devices=Object.keys(s.devices).length; }
      catch(e){ storageError=String(e&&e.message||e); }
      return json(200,{ok:true,service:'chengliu',do:true,devices,storageError});
    }
    const s=await this.load();
    if(url.pathname==='/ws'){
      const device=await this.deviceByToken((req.headers.get('authorization')||'').replace(/^Bearer /,''));
      if(!device) return json(401,{error:'bad_device_token'});
      const pair=new WebSocketPair(); const [client,server]=Object.values(pair);
      this.ctx.acceptWebSocket(server); server.serializeAttachment({deviceId:device.id});
      const cursor=Number(url.searchParams.get('cursor')||0);
      for(const m of device.queue) if(!m.acked&&m.seq>cursor) server.send(JSON.stringify(m));
      return new Response(null,{status:101,webSocket:client});
    }
    const raw=req.method==='GET'?'':await req.text();
    let body={}; try{body=raw?JSON.parse(raw):{};}catch{return json(400,{error:'bad_json'});}
    const assistant=async()=>{const e=await this.verifyAssistant(raw,req); if(e) return json(401,{error:e}); return null;};
    const app=async()=>await this.deviceByToken((req.headers.get('authorization')||'').replace(/^Bearer /,''));
    try{
      if(req.method==='POST'&&url.pathname==='/pair/code'){ const e=await assistant(); if(e)return e;
        const code=rand(9); s.pairCodes[await sha256(code)]={expiresAt:Date.now()+30*60*1000,used:false};
        await this.save(); return json(200,{code,expiresInSec:1800}); }
      if(req.method==='POST'&&url.pathname==='/pair/redeem'){
        const rec=s.pairCodes[await sha256(body.code||'')];
        if(!rec||rec.used||rec.expiresAt<Date.now()) return json(401,{error:'pair_code_invalid_or_used'});
        rec.used=true; const token=rand(32);
        const device={id:newId('dev'),name:String(body.deviceName||'phone').slice(0,40),
          tokenHash:await sha256(token),revoked:false,assistantRevoked:false,seq:0,cursor:0,
          queue:[],nodes:{},scores:{},chat:[],chatClientIds:[],tasks:{},createdAt:now()};
        s.devices[device.id]=device; await this.save();
        return json(200,{deviceId:device.id,deviceToken:token}); }
      // assistant side
      if(url.pathname.startsWith('/assistant/')){ const e=await assistant(); if(e)return e;
        const device=s.devices[body.deviceId||url.searchParams.get('deviceId')];
        if(req.method==='GET'&&url.pathname==='/assistant/devices')
          return json(200,{devices:Object.values(s.devices).map(d=>({id:d.id,name:d.name,revoked:d.revoked,assistantRevoked:d.assistantRevoked,online:this.online(d),nodes:Object.keys(d.nodes).length,createdAt:d.createdAt}))});
        if(!device||device.revoked) return json(404,{error:'device_not_found'});
        if(req.method==='POST'&&url.pathname==='/assistant/push'){
          if(device.assistantRevoked) return json(403,{error:'assistant_revoked_by_user'});
          const{added,skipped}=await this.addNodes(device,body.nodes,'pushed');
          const msg=this.enqueue(device,'nodes.push',{nodes:added,policy:body.policy||'import_only_dead_switch'});
          await this.save(); return json(200,{msgId:msg.msgId,seq:msg.seq,deliveredOnline:this.online(device),added:added.map(publicNode),skipped}); }
        if(req.method==='POST'&&url.pathname==='/assistant/command'){
          if(device.assistantRevoked) return json(403,{error:'assistant_revoked_by_user'});
          const tier=TIERS[body.type]; if(!tier) return json(403,{error:'forbidden_command'});
          if(tier==='sensitive'&&!['user_chat','app_confirm'].includes(body.authorisedBy))
            return json(403,{error:'sensitive_needs_confirmation',tier});
          const cmd={commandId:newId('cmd'),type:body.type,params:body.params||{},authorisedBy:body.authorisedBy||null,tier,issuedAt:now()};
          this.applyMirror(device,cmd); const msg=this.enqueue(device,'command',cmd); await this.save();
          return json(200,{commandId:cmd.commandId,msgId:msg.msgId,seq:msg.seq,tier,deliveredOnline:this.online(device)}); }
        if(req.method==='POST'&&url.pathname==='/assistant/chat'){
          const m={chatId:newId('chat'),role:'assistant',kind:body.kind||'text',text:String(body.text||'').slice(0,4000),taskId:body.taskId||null,status:'sent',ts:now()};
          device.chat.push(m); this.enqueue(device,'chat.reply',m); await this.save(); return json(200,{chatId:m.chatId}); }
        if(req.method==='POST'&&url.pathname==='/assistant/task/update'){
          let task=device.tasks[body.taskId];
          if(!task){task={taskId:body.taskId||newId('task'),requestText:body.requestText||'',status:'received',progress:[],resultCard:null,confirmed:false,createdAt:now(),updatedAt:now()};device.tasks[task.taskId]=task;}
          if(body.status)task.status=body.status;
          if(body.progressText)task.progress.push({text:String(body.progressText).slice(0,500),at:now()});
          if(body.resultText)task.resultCard={kind:'result_card',text:String(body.resultText).slice(0,2000),commandIds:body.commandIds||[]};
          task.updatedAt=now();
          this.enqueue(device,'chat.task',{taskId:task.taskId,requestText:task.requestText,status:task.status,progress:task.progress,resultCard:task.resultCard,updatedAt:task.updatedAt});
          await this.save(); return json(200,{taskId:task.taskId,status:task.status}); }
        if(req.method==='GET'&&url.pathname==='/assistant/tasks')
          return json(200,{tasks:Object.values(device.tasks).slice(-50)});
        if(req.method==='GET'&&url.pathname==='/assistant/receipts')
          return json(200,{receipts:s.receipts.filter(r=>r.deviceId===device.id).slice(-100)});
        if(req.method==='GET'&&url.pathname==='/assistant/ranking'){
          const key=(url.searchParams.get('netType')||'wifi')+':'+(url.searchParams.get('carrierHash')||'none');
          return json(200,{networkKey:key,ranking:device.scores[key]||[]}); }
        if(req.method==='POST'&&url.pathname==='/assistant/device/revoke'){
          device.revoked=true; await this.save(); return json(200,{revoked:true}); }
        return json(404,{error:'not_found'});
      }
      // app side
      if(url.pathname.startsWith('/app/')){ const device=await app();
        if(!device) return json(401,{error:'bad_device_token'});
        if(req.method==='POST'&&url.pathname==='/app/nodes/sync'){
          if(body.userAuthorized!==true) return json(403,{error:'user_authorization_required'});
          const{added,skipped}=await this.addNodes(device,body.nodes,'user_imported'); await this.save();
          return json(200,{synced:added.map(publicNode),skipped}); }
        if(req.method==='POST'&&url.pathname==='/app/speed'){
          const net=body.network||{}; const key=(net.type||'wifi')+':'+(net.carrierHash||'none');
          const entries=(body.results||[]).map(r=>({nodeId:r.nodeId,success:!!r.success,latencyMs:r.latencyMs??null,jitterMs:r.jitterMs??null,lossPct:r.lossPct??null,bandwidthMbps:r.bandwidthMbps??null,ts:r.ts||now()}));
          device.scores[key]=entries.sort((a,b)=>(a.latencyMs??1e9)-(b.latencyMs??1e9));
          for(const e of entries){const n=device.nodes[e.nodeId]; if(n){n.consecutiveFails=e.success?0:(n.consecutiveFails||0)+1;n.health=e.success?'alive':(n.consecutiveFails>=3?'dead':'degraded');}}
          await this.save(); return json(200,{networkKey:key,ranking:device.scores[key]}); }
        if(req.method==='POST'&&url.pathname==='/app/receipt'){
          s.receipts.push({deviceId:device.id,...body,receivedAt:now()}); if(s.receipts.length>500)s.receipts=s.receipts.slice(-500);
          await this.save(); return json(200,{ok:true}); }
        if(req.method==='POST'&&url.pathname==='/app/token/rotate'){
          const token=rand(32); device.tokenHash=await sha256(token); await this.save(); return json(200,{deviceToken:token}); }
        if(req.method==='POST'&&url.pathname==='/app/assistant/revoke'){
          device.assistantRevoked=true; await this.save(); return json(200,{assistantRevoked:true}); }
        if(req.method==='POST'&&url.pathname==='/app/assistant/restore'){
          device.assistantRevoked=false; await this.save(); return json(200,{assistantRevoked:false}); }
        if(req.method==='POST'&&url.pathname==='/app/chat'){
          if(body.clientMsgId&&device.chatClientIds.includes(body.clientMsgId)) return json(200,{duplicate:true});
          if(body.clientMsgId)device.chatClientIds.push(body.clientMsgId);
          const userMsg={chatId:newId('chat'),clientMsgId:body.clientMsgId||null,role:'user',kind:'text',text:String(body.text||'').slice(0,2000),status:'delivered',ts:now()};
          device.chat.push(userMsg);
          const task={taskId:newId('task'),requestText:userMsg.text,status:'received',
            progress:[{text:'已收到，助手开始处理。',at:now()}],resultCard:null,confirmed:false,createdAt:now(),updatedAt:now()};
          device.tasks[task.taskId]=task;
          this.enqueue(device,'chat.task',{taskId:task.taskId,requestText:task.requestText,status:task.status,progress:task.progress,resultCard:null,updatedAt:task.updatedAt});
          await this.save(); return json(200,{userMsg,task:{taskId:task.taskId,status:task.status}}); }
        if(req.method==='POST'&&url.pathname==='/app/task/confirm'){
          const task=device.tasks[body.taskId]; if(!task) return json(404,{error:'task_not_found'});
          if(task.status!=='needs_confirmation') return json(409,{error:'task_not_waiting_confirmation'});
          task.confirmed=body.approve===true; task.status=task.confirmed?'in_progress':'failed'; task.updatedAt=now();
          task.progress.push({text:task.confirmed?'已确认，助手继续执行。':'你取消了这个任务，未执行。',at:now()});
          this.enqueue(device,'chat.task',{taskId:task.taskId,requestText:task.requestText,status:task.status,progress:task.progress,resultCard:task.resultCard,updatedAt:task.updatedAt});
          await this.save(); return json(200,{taskId:task.taskId,status:task.status}); }
        return json(404,{error:'not_found'});
      }
      return json(404,{error:'not_found'});
    }catch(e){ return json(400,{error:String(e.message||e)}); }
  }
  async webSocketMessage(ws,text){ let m; try{m=JSON.parse(text);}catch{return;}
    const s=await this.load(); const deviceId=ws.deserializeAttachment()?.deviceId; const device=s.devices[deviceId]; if(!device)return;
    if(m.type==='ack'){const msg=device.queue.find(q=>q.msgId===m.msgId); if(msg){msg.acked=true;device.cursor=Math.max(device.cursor,msg.seq);}}
    if(m.type==='receipt'){s.receipts.push({deviceId,...m.receipt,receivedAt:now()});}
    await this.save();
  }
  async webSocketClose(){}
  async webSocketError(){}
}
export default{ async fetch(req,env){
  try{
    const url=new URL(req.url);
    if(req.method==='GET'&&url.pathname==='/health'&&url.searchParams.get('do')!=='1')
      return json(200,{ok:true,service:'chengliu',worker:true,build:'v3-do2',binding:!!env.CHENGLIU});
    if(!env.CHENGLIU) return json(500,{error:'binding_missing',detail:'env.CHENGLIU undefined'});
    const id=env.CHENGLIU.idFromName('main');
    return await env.CHENGLIU.get(id).fetch(req);
  }catch(e){
    return json(500,{error:'worker_exception',detail:String(e&&e.message||e),stack:String(e&&e.stack||'').split('\n').slice(0,4)});
  }
}};
