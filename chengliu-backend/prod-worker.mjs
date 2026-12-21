// 澄流后端二分定位极简版 v8-minimal：完整版备份 prod-worker-full.mjs
export class ChengliuDO2{
  constructor(state,env){this.state=state;this.env=env;}
  async fetch(req){ return new Response(JSON.stringify({ok:true,build:'v8-minimal',do:true}),{headers:{'content-type':'application/json'}}); }
}
export { ChengliuDO2 as ChengliuDO };
export default{ async fetch(req,env){
  const url=new URL(req.url);
  if(url.pathname==='/health') return new Response(JSON.stringify({ok:true,build:'v8-minimal'}),{headers:{'content-type':'application/json'}});
  return new Response(JSON.stringify({error:'not_found'}),{status:404,headers:{'content-type':'application/json'}});
}};
