export class ChengliuDO2{ constructor(state,env){this.state=state;this.env=env;} async fetch(){return new Response('do ok');} }
export { ChengliuDO2 as ChengliuDO };
export default{ async fetch(req){ const u=new URL(req.url); if(u.pathname==='/health') return Response.json({ok:true,build:'v9-nodo'}); return new Response('hello v9'); } };
