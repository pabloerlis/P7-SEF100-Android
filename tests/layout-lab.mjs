import assert from 'node:assert/strict';
import fs from 'node:fs';
import {chromium} from 'playwright';
const html=fs.readFileSync('lab/index.html','utf8');
const browser=await chromium.launch({headless:true,args:['--no-sandbox']});
try{
 for(const [width,height] of [[320,470],[360,560],[412,650],[360,380],[800,280],[800,600]]){
  const page=await browser.newPage({viewport:{width,height}});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.addInitScript(()=>{window.NativeLab={ready(){},chooseUsb(){},request(){},disconnect(){},copyLog(){}};});
  await page.goto('file://'+process.cwd()+'/lab/index.html');
  await page.evaluate(()=>LabHost.state({connected:false,opening:false,nativeUsb:true,nativeVersion:'1.0.3',baud:115200,ending:'LF',version:'0.5.0',message:'USB desconectado',sha:'abc'}));
  for(const name of ['manual','board','meter','auto','serial','settings']){
   await page.locator('[data-page="'+name+'"]').click();
   const selectors=name==='manual'?['[data-manual-part="out"]','[data-manual-part="in"]']:name==='auto'?['[data-auto-part="patterns"]','[data-auto-part="editor"]']:name==='settings'?['[data-settings-part="comm"]','[data-settings-part="api"]','[data-settings-part="about"]']:[];
   for(const selector of [null,...selectors]){
    if(selector&&!(await page.locator(selector).isVisible()))continue;
    if(selector)await page.locator(selector).click();
    const bad=await page.evaluate(()=>{
     const nodes=[...document.querySelectorAll('header button,main section:not([hidden]) button,main section:not([hidden]) input,main section:not([hidden]) select,main section:not([hidden]) textarea,main section:not([hidden]) .led')];
     return nodes.filter(x=>x.getClientRects().length).map(x=>({name:x.id||x.textContent.trim(),r:x.getBoundingClientRect()})).filter(x=>x.r.top<-.5||x.r.left<-.5||x.r.bottom>innerHeight+.5||x.r.right>innerWidth+.5).map(x=>x.name);
    });
    assert.deepEqual(bad,[],width+'x'+height+' '+name+' '+selector);
   }
  }
  assert.deepEqual(errors,[]);
  await page.close();
 }
 console.log('Layout sem estouro de controles nas seis dimensões testadas.');
}finally{await browser.close();}
