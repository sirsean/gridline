const assert = require('node:assert/strict');
const path = require('node:path');
const { plan, neighbor, Session, slots } = require('../preview/popularity-model.js');
const ids = ['youtube','yttv','netflix','apple','disney','mlb','chsn','prime','plex','hdmi'];
const example = Object.fromEntries(ids.map((id,i) => [id,[128,91,75,41,34,25,21,17,13,8][i]]));
const location = p => [p.row,p.col];

function modelChecks() {
  let placements = plan(ids, example);
  assert.equal(placements.find(p=>p.distance===0).id,'youtube');
  assert.deepEqual([0,1,2].map(d=>placements.filter(p=>p.distance===d).length),[1,4,5]);
  const changed = {...example,netflix:100};
  const sameBand = plan(ids,changed,placements);
  for(const id of ids)assert.deepEqual(location(sameBand.find(p=>p.id===id)),location(placements.find(p=>p.id===id)));
  const ties = Object.fromEntries(ids.map(id=>[id,100]));
  const tied = plan(ids,ties,placements);
  for(const id of ids)assert.deepEqual(location(tied.find(p=>p.id===id)),location(placements.find(p=>p.id===id)));

  let seed=741;
  for(let i=0;i<500;i++){
    const counts=Object.fromEntries(ids.map(id=>{seed=(Math.imul(seed,1664525)+1013904223)>>>0;return [id,seed%101]}));
    const next=plan(ids,counts,placements);
    const cost=next.reduce((sum,p)=>sum+p.count*p.distance,0);
    const optimum=Object.values(counts).sort((a,b)=>b-a).reduce((sum,c,n)=>sum+c*slots[n].distance,0);
    assert.equal(cost,optimum,'Layout must minimize expected arrow presses for these counts');
    assert.equal(new Set(next.map(p=>p.row+','+p.col)).size,ids.length);
    for(const p of next){
      const before=placements.find(q=>q.id===p.id);
      if(before.distance===p.distance)assert.deepEqual(location(p),location(before),'Same-band apps must retain their slots');
    }
    placements=next;
  }

  const nodes=[...placements,{id:'all-apps',row:2,col:3}];
  const center=placements.find(p=>p.distance===0).id;
  const distances=new Map([[center,0]]),queue=[center];
  while(queue.length){
    const id=queue.shift();
    for(const direction of ['up','down','left','right']){
      const to=neighbor(nodes,id,direction);
      if(!distances.has(to)){distances.set(to,distances.get(id)+1);queue.push(to)}
    }
  }
  for(const p of placements)assert.equal(distances.get(p.id),p.distance,'Real D-pad graph must match geometric distance');

  const session=new Session(ids,example);session.show();
  const before=session.published;session.setCount('plex',1000);
  assert.equal(session.published,before);
  assert.throws(()=>session.publish(),/visible/);
  session.show();assert.equal(session.published,before,'Repeated Home may not publish a pending ranking');
  session.hide();assert.equal(session.centerId(),'plex');
  session.show();assert.equal(session.centerId(),'plex');
  const zero=new Session(ids);zero.show();assert.equal(zero.centerId(),'youtube');
  console.log('Model passed: minimum weighted click cost across 500 histories, stable ties/bands, D-pad reachability, frozen visible snapshots.');
}

async function browserChecks(){
  const {chromium}=require(process.env.GRIDLINE_PLAYWRIGHT||'playwright');
  const browser=await chromium.launch({executablePath:process.env.GRIDLINE_BROWSER||undefined,headless:true,args:['--no-sandbox','--disable-background-networking']});
  try{
    const page=await browser.newPage({viewport:{width:2292,height:1150}});
    const errors=[];page.on('pageerror',e=>errors.push(e.message));
    await page.goto('file://'+path.resolve(__dirname,'../preview/popularity.html'),{waitUntil:'domcontentloaded'});
    await page.evaluate(()=>document.fonts.ready);
    assert.equal(await page.locator('.card[data-app]').count(),11);
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'youtube');
    assert.equal(await page.locator('.card .count').count(),0);
    assert.equal(await page.locator('[data-app="youtube"]').getAttribute('aria-label'),'YouTube');
    const litParts=id=>page.locator(`[data-app="${id}"] svg > :not(.rim)`).evaluateAll(parts=>
      parts.filter(p=>Number(getComputedStyle(p).opacity)>0).map(p=>p.getAttribute('class')));
    assert.deepEqual(await litParts('all-apps'),[]);
    assert.deepEqual(await litParts('hdmi'),[]);
    assert.deepEqual(await litParts('plex'),['corner']);
    assert.deepEqual(await litParts('mlb'),['corner','trace']);
    assert.deepEqual(await litParts('apple'),['corner','trace','branch']);
    assert.deepEqual(await litParts('netflix'),['corner','trace','branch','accent']);
    await page.locator('#viewport').screenshot({path:path.resolve(__dirname,'../preview/popularity-concept.png')});
    const snapshot=()=>page.locator('.card').evaluateAll(cards=>cards.map(c=>({id:c.dataset.app,row:c.style.gridRow,col:c.style.gridColumn,brightness:c.style.getPropertyValue('--b'),detail:c.style.getPropertyValue('--accent')})));
    const before=await snapshot();
    await page.locator('[data-counter="plex"]').fill('1000');
    await page.locator('[data-counter="plex"]').dispatchEvent('change');
    assert.deepEqual(await snapshot(),before,'Editing private counts must not change visible cards');
    await page.locator('#home-control').click();
    assert.deepEqual(await snapshot(),before,'Home pressed while visible must not reorder');
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'youtube');
    await page.locator('#settings-nav').click();
    assert.equal(await page.locator('#side-panel').isVisible(),true);
    assert.equal(await page.locator('#cover').isVisible(),false);
    assert.deepEqual(await snapshot(),before,'Partially obscuring Home may not publish a pending layout');
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#side-panel').isVisible(),false);
    assert.deepEqual(await snapshot(),before,'Closing a side panel must retain the visible snapshot');
    await page.locator('[data-app="youtube"]').click();
    assert.equal(await page.locator('#cover').isVisible(),true);
    assert.equal(await page.locator('#cover').evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(8, 10, 11)');
    const after=await snapshot();
    const promoted=after.find(p=>p.id==='plex');assert.deepEqual([promoted.row,promoted.col],['2','3']);
    assert.equal(promoted.brightness,'100%');
    assert.equal(promoted.detail,'1');
    assert.equal(after.find(p=>p.id==='youtube').brightness,'100%');
    assert.equal(await page.locator('[data-counter="youtube"]').inputValue(),'51');
    assert.equal(await page.locator('[data-counter="plex"]').inputValue(),'1000');
    await page.locator('#return-home').click();
    assert.equal(await page.locator('#cover').isVisible(),false);
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'plex');
    assert.deepEqual(await snapshot(),after,'Returning Home only reveals the already-prepared layout');
    await page.keyboard.press('ArrowUp');
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'yttv');
    await page.keyboard.press('Escape');
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'plex');
    assert.deepEqual(await snapshot(),after);
    // Even while partially navigating elsewhere in Home, the published layout stays put.
    await page.locator('[data-counter="hdmi"]').fill('2000');
    await page.locator('[data-counter="hdmi"]').dispatchEvent('change');
    assert.deepEqual(await snapshot(),after);
    assert.deepEqual(errors,[]);
    await page.goto('file://'+path.resolve(__dirname,'../preview/popularity.html')+'?zero',{waitUntil:'domcontentloaded'});
    await page.evaluate(()=>document.fonts.ready);
    assert.ok((await snapshot()).filter(c=>c.id!=='all-apps').every(c=>c.brightness==='0%' && c.detail==='0'));
    assert.equal(await page.locator(':focus').getAttribute('data-app'),'youtube');
    await page.locator('#viewport').screenshot({path:path.resolve(__dirname,'../preview/popularity-zero.png')});
    console.log('Browser passed: center focus, count-free circuitry, frozen visible grid, opaque cover before promotion, atomic return, arrow navigation; no script errors.');
  }finally{await browser.close()}
}

modelChecks();
if(!process.argv.includes('--model-only'))browserChecks().catch(e=>{console.error(e);process.exitCode=1});
