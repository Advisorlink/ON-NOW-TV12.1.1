(function(plans){
const logos=['netflix.svg','prime.svg','disney.svg','spotify.png','kayo.png','stan.svg','extra-logos/binge.png','extra-logos/paramount-plus-full.png','extra-logos/apple-tv.png','extra-logos/hbo-max.png','extra-logos/foxtel-now.png','extra-logos/britbox.png','extra-logos/apple-music.png','extra-logos/ufc-fight-pass.png','extra-logos/youtube-premium.png','extra-logos/crunchyroll.png','extra-logos/amazon-music-unlimited.png','extra-logos/dazn.png'];
const money=n=>n.toLocaleString('en-AU',{style:'currency',currency:'AUD'});
const services=document.getElementById('services'),extra=document.getElementById('extra');
const originalCount=6;
const moreServices=document.getElementById('more-services'),moreButton=document.getElementById('more-platforms');
const selected=plans.map((p,i)=>({on:i<originalCount,plan:p.default,monthly:0}));
let currentTotal=1391.28,animation;
const otgEnabled=document.getElementById('otg-enabled'),otgSelect=document.getElementById('otg-people');
let otgPeople=0;
function addonAnnual(){return otgEnabled.checked?80+50*otgPeople:0}
function annualTotal(){return 200+addonAnnual()}
function firstYearTotal(){return annualTotal()+250}
function fmtPrice(n){return money(n).replace(/\.00$/,'')}
function updateOtg(){
 const active=otgEnabled.checked,add=addonAnnual(),annual=annualTotal(),first=firstYearTotal();
 document.getElementById('otg-options').hidden=!active;otgSelect.disabled=!active;
 otgSelect.value=otgPeople;
 document.getElementById('onnow-price').textContent=fmtPrice(annual)+' / yr';
 document.getElementById('annual-label').textContent=active?'Annual total with add-on':'Annual membership';
 document.getElementById('annual-price').textContent=fmtPrice(annual);
 document.getElementById('annual-detail').textContent=active?'TV $200 + On the Go '+fmtPrice(add):'Entertainment access';
 document.getElementById('year-one-price').textContent=fmtPrice(first);
 document.getElementById('recurring-price').textContent='Then '+fmtPrice(annual)+' each year';
}
otgEnabled.addEventListener('change',()=>update());
otgSelect.addEventListener('change',()=>{if(otgEnabled.checked){otgPeople=Math.max(0,Math.min(5,Number(otgSelect.value)||0));update()}});
function cardHtml(p,i){
 const label=(i===15)?'<span class="logo-with-label"><img alt="" src="'+logos[i]+'"><span>'+p.name+'</span></span>':'<img alt="'+p.name+'" src="'+logos[i]+'">';
 const optionHtml=p.manual?'<input type="number" class="monthly-plan" id="plan'+i+'" min="0" step="0.01" inputmode="decimal" placeholder="Your $/month" aria-label="'+p.name+' monthly cost in Australian dollars">':'<select id="plan'+i+'" aria-label="'+p.name+' plan">'+p.choices.map((c,k)=>'<option value="'+k+'" '+(k===selected[i].plan?'selected':'')+'>'+c[0]+' · '+(c[0].toLowerCase().includes('annual')?money(c[1])+'/yr':money(c[1]/12)+'/mo')+'</option>').join('')+'</select>';
 return '<article class="service" id="card'+i+'" style="--c:'+p.color+'"><button class="select-service" type="button" aria-pressed="'+selected[i].on+'" aria-label="Include '+p.name+'" data-index="'+i+'"><span class="tick" aria-hidden="true">✓</span>'+label+'</button><div class="cost" id="cost'+i+'"></div>'+optionHtml+'<a class="source" href="'+p.source+'" target="_blank" rel="noopener noreferrer">'+(p.manual?'Check your subscription':'Price source')+'</a></article>';
}
function showMore(open){
 moreServices.hidden=!open;
 moreButton.setAttribute('aria-expanded',String(open));
 moreButton.querySelector('span').textContent=open?'Show fewer streaming platforms':'Show more streaming platforms';
}
moreButton.addEventListener('click',()=>showMore(moreServices.hidden));
function render(){
 services.innerHTML=plans.slice(0,originalCount).map(cardHtml).join('');
 moreServices.innerHTML=plans.slice(originalCount).map((p,i)=>cardHtml(p,i+originalCount)).join('');
 document.querySelectorAll('.select-service').forEach(b=>b.addEventListener('click',()=>{
  let i=Number(b.dataset.index);
  if(plans[i].manual&&!selected[i].monthly){document.getElementById('plan'+i).focus();return}
  selected[i].on=!selected[i].on;update()
 }));
 plans.forEach((p,i)=>{
  const control=document.getElementById('plan'+i);
  if(p.manual){control.addEventListener('input',()=>{selected[i].monthly=Math.max(0,Number(control.value)||0);selected[i].on=selected[i].monthly>0;update()})}
  else{control.addEventListener('change',()=>{selected[i].plan=Number(control.value);selected[i].on=true;update()})}
 });
 update(false)
}
function draw(n){document.getElementById('total').textContent=money(n);document.getElementById('saving').textContent=money(Math.abs(n-annualTotal()));document.getElementById('first').textContent=money(Math.abs(n-firstYearTotal()));document.getElementById('mobile-value').textContent=money(Math.abs(n-annualTotal()));document.getElementById('mobile-label').textContent=n>=annualTotal()?'Potential annual savings':'Extra annual cost';}
function update(animated=true){updateOtg();let total=Math.max(0,Number(extra.value)||0)*12,count=0;plans.forEach((p,i)=>{let s=selected[i],v=p.manual?s.monthly*12:p.choices[s.plan][1],card=document.getElementById('card'+i);card.classList.toggle('active',s.on);card.classList.toggle('off',!s.on);card.querySelector('button').setAttribute('aria-pressed',s.on);if(!p.manual)card.querySelector('select').value=s.plan;document.getElementById('cost'+i).innerHTML=p.manual&&!v?'Enter your price':money(v)+'<small> / yr</small>';if(s.on){total+=v;count++}});document.getElementById('count').textContent=count+' service'+(count!==1?'s':'')+' selected';let extraCount=selected.slice(originalCount).filter(s=>s.on).length;document.getElementById('more-count').textContent=extraCount?extraCount+' extra selected':(plans.length-originalCount)+' more choices';document.getElementById('bar-total').textContent=money(total);const max=Math.max(total,annualTotal());document.getElementById('bar').style.width=(total/max*100)+'%';document.getElementById('onbar').style.width=(annualTotal()/max*100)+'%';document.getElementById('saving-label').textContent=total>=annualTotal()?'Potential ongoing annual savings':'On Now TV costs more annually by';document.getElementById('first-label').textContent=total>=firstYearTotal()?'Potential first-year savings':'On Now TV costs more in year one by';document.getElementById('saving').style.color=total>=annualTotal()?'#85fadd':'#ffbd98';cancelAnimationFrame(animation);let from=currentTotal;if(!animated||matchMedia('(prefers-reduced-motion: reduce)').matches){currentTotal=total;draw(total);return}let start=performance.now();function frame(now){let t=Math.min(1,(now-start)/460);currentTotal=from+(total-from)*(1-Math.pow(1-t,3));draw(currentTotal);if(t<1)animation=requestAnimationFrame(frame);else{currentTotal=total;draw(total)}}animation=requestAnimationFrame(frame)}
document.getElementById('all').onclick=()=>{selected.forEach((s,i)=>s.on=!plans[i].manual||s.monthly>0);showMore(true);update()};document.getElementById('clear').onclick=()=>{selected.forEach(s=>s.on=false);update()};document.getElementById('reset').onclick=()=>{selected.forEach((s,i)=>{s.on=i<originalCount;s.plan=plans[i].default;s.monthly=0;if(plans[i].manual)document.getElementById('plan'+i).value=''});extra.value=0;otgEnabled.checked=false;otgPeople=0;showMore(false);update()};extra.addEventListener('input',()=>update());render();if('IntersectionObserver'in window){document.documentElement.classList.add('js');const io=new IntersectionObserver(entries=>entries.forEach(e=>{if(e.isIntersecting){e.target.classList.add('visible');io.unobserve(e.target)}}),{threshold:.1});document.querySelectorAll('.reveal').forEach(el=>io.observe(el))}

if('IntersectionObserver' in window){let compareVisible=false,resultVisible=false;const mini=document.getElementById('mobile-total');const show=()=>{mini.hidden=!(compareVisible&&!resultVisible)};const io2=new IntersectionObserver(es=>{es.forEach(e=>{if(e.target.id==='compare')compareVisible=e.isIntersecting;else resultVisible=e.isIntersecting});show()},{threshold:0});io2.observe(document.getElementById('compare'));io2.observe(document.getElementById('result'))}
})(window.onNowPlans);
