(function(){
const now=Date.now(),H=3600000;
const cats=[['1','Australia'],['2','Sport'],['3','Movies'],['4','Entertainment'],['5','News'],['6','Kids'],['7','Documentaries'],['8','UK'],['9','USA']].map(c=>({id:c[0],name:c[1]}));
const names={1:['Nine','Seven','ABC TV','SBS','10','9Gem','7mate','ABC News','SBS Viceland','10 Bold','9Go!','7two'],2:['Fox Sports 501','Fox Footy','Fox League','Kayo Sports 1','ESPN','ESPN 2','beIN Sports 1','Sky Sports F1','Optus Sport 1','Main Event'],3:['Fox Movies Premiere','Fox Action','Fox Comedy','Fox Thriller','Sky Cinema Hits'],4:['Fox8','Arena','Comedy Central','UKTV','Lifestyle','BBC First'],5:['Sky News','CNN','BBC News','Al Jazeera'],6:['Nickelodeon','Cartoon Network','ABC Kids','Disney Jr'],7:['Discovery','Nat Geo','History','Animal Planet'],8:['BBC One','ITV1','Channel 4'],9:['NBC','CBS','FOX','ABC US']};
const shows=['The Block','Home and Away','Have You Been Paying Attention?','AFL: Collingwood v Carlton','NRL: Storm v Panthers','MasterChef Australia','Four Corners','The Project','Hard Quiz','Bluey','Formula 1: Abu Dhabi Grand Prix','Top Gun: Maverick','The Chase Australia','Border Security','Gogglebox Australia','Premier League: Arsenal v Chelsea','Planet Earth III','News at Six','Married at First Sight','Better Homes and Gardens'];
const ch=[],epg={};let n=100;
cats.forEach(c=>{c.n=0;(names[c.id]||[]).forEach((nm,i)=>{const id='c'+(n++);c.n++;ch.push({id,n:nm,l:String(n),g:'',c:c.id,e:id,a:i%3==0});
 if(nm=='10 Bold')return;const l=[];let t=Math.floor(now/H)*H-3*H-(i%2)*1800000,k=(n*7)%shows.length;while(t<now+30*H){const d=[30,60,60,90,120,45][(k+i)%6]*60000;l.push([shows[k%shows.length],t,t+d,'A look at what is coming up in this episode, with all the action, drama and surprises you would expect. Guests join the team in the studio.']);t+=d;k+=3}epg[id]=l})});
const by={};ch.forEach(c=>by[c.id]=c);let favs=new Set(['c100','c112','c104','c113']),rem=new Set();
const A={boot:()=>({user:'jason',total:ch.length,version:'2.13.0',cats,favs:[...favs],hero:by.c112,reminders:[...rem]}),
 channels:a=>a=='__fav__'?ch.filter(c=>favs.has(c.id)):ch.filter(c=>c.c==a),
 now:a=>{const o={};a.split(',').forEach(i=>{const r=epg[i];if(!r)return;const k=r.findIndex(p=>p[2]>Date.now());if(k>=0)o[i]=[r[k],r[k+1].slice(0,3)]});return o},
 grid:a=>{const o={};a.split(',').forEach(i=>o[i]=(epg[i]||[]).filter(p=>p[2]>now-H&&p[1]<now+24*H).map(p=>p.slice(0,3)));return o},
 epg:a=>epg[a]||[],
 search:a=>{const q=a.toLowerCase(),pr=[];ch.forEach(c=>(epg[c.id]||[]).forEach(p=>{if(p[2]>now&&p[0].toLowerCase().includes(q)&&pr.length<60)pr.push({c,p:p.slice(0,3)})}));pr.sort((x,y)=>x.p[1]-y.p[1]);return {ch:ch.filter(c=>c.n.toLowerCase().includes(q)),pr}},
 art:a=>fetch('/api/epg/art?title='+encodeURIComponent(a)).then(r=>r.json()).then(d=>d.backdrop||d.poster||'').catch(()=>''),
 sports:()=>fetch('/api/sportshub/live?tier=3').then(r=>r.json()).catch(()=>null)};
window.Box={ask:(id,k,a)=>{Promise.resolve(A[k]?A[k](a):null).then(d=>setTimeout(()=>window.onBox(id,d),120))},play:(id,s)=>{window.played=id+'|'+s;console.log('PLAY',id,s)},fav:id=>{favs.has(id)?favs.delete(id):favs.add(id);return favs.has(id)},
 remind:(id,t,s)=>{const k=by[id].e+':'+s;rem.has(k)?rem.delete(k):rem.add(k);return rem.has(k)},open:w=>{window.opened=w;console.log('OPEN',w)},game:j=>{window.opened='game';console.log('GAME')}};
})();
