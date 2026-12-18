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
   const selectors=name==='manual'?['[data-manual-part="out"]','[data-manual-part="in"]']:name==='auto'?['[data-auto-part="patterns"]','[data-auto-part="editor"]','[data-auto-part="test"]']:name==='settings'?['[data-settings-part="comm"]','[data-settings-part="api"]','[data-settings-part="about"]']:[];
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
  await page.locator('[data-page="manual"]').click();
  assert.equal(await page.locator('#inputs svg.lens').count(),16);
  assert.equal(await page.locator('#outputs button svg.lens').count(),24);
  assert.equal(await page.locator('#inputs button').count(),0);
  assert.deepEqual(await page.locator('#inputs .led-number').allTextContents(),Array.from({length:16},(_,i)=>String(i+1).padStart(2,'0')));
  assert.deepEqual(await page.locator('#outputs .led-number').allTextContents(),Array.from({length:24},(_,i)=>String(i+17)));
  assert.equal(await page.locator('#manual svg filter feGaussianBlur[stdDeviation="4"]').count(),40);
  assert.equal(await page.locator('#manual svg .led-glow[filter]').count(),40);
  assert.equal(await page.locator('#manual svg [filter]:not(.led-glow)').count(),0);
  assert.equal(await page.locator('#inputs svg radialGradient[id$="-body"] stop[stop-color="#0b3619"]').count(),16);
  assert.equal(await page.locator('#outputs svg radialGradient[id$="-body"] stop[stop-color="#410b10"]').count(),24);
  assert.equal(await page.locator('#manual svg clipPath path[d="M55 162 L55 85 A45 45 0 0 1 145 85 L145 162 Z"]').count(),40);
  assert.equal(await page.locator('#manual svg g[clip-path] .led-reflections').count(),40);
  assert.equal(await page.locator('#manual svg .led-reflections path[d="M132 72 Q138 82 138 99 L138 145"]').count(),40);
  assert.equal(await page.locator('#manual svg rect[y="175"][height="59"]').count(),40);
  assert.equal(await page.locator('#manual svg rect[y="175"][height="45"]').count(),40);
  assert.equal(await page.evaluate(()=>new Set([...document.querySelectorAll('#manual svg defs [id]')].map(x=>x.id)).size),360);
  if(height>=351){
    const boxes=await page.evaluate(()=>({input:document.querySelector('.in-card').getBoundingClientRect().bottom,output:document.querySelector('.out-card').getBoundingClientRect().top}));
    assert.ok(boxes.input<=boxes.output,JSON.stringify({width,height,boxes}));
  }
  // Nas dimensões reduzidas, testar as duas subpáginas e a geometria das lentes.
  for(const part of ['out','in']){
   const tab=page.locator('[data-manual-part="'+part+'"]');
   if(await tab.isVisible())await tab.click();
   const lenses=await page.locator('#manual .lens:visible').evaluateAll(nodes=>nodes.map(x=>{const r=x.getBoundingClientRect();return {w:r.width,h:r.height,left:r.left,top:r.top,right:r.right,bottom:r.bottom};}));
   assert.ok(lenses.length>0);
   for(const r of lenses){assert.ok(r.w>=5&&Math.abs(r.w-r.h*136/240)<=1.5&&r.left>=0&&r.top>=0&&r.right<=width+.5&&r.bottom<=height+.5,JSON.stringify({width,height,r}));}
  }
  assert.deepEqual(errors,[]);
  await page.close();
 }

 // Simulação de uma conexão real: sincronizar sem escrever, respeitar confirmação e limpar na desconexão.
 const page=await browser.newPage({viewport:{width:412,height:650}});
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.addInitScript(()=>{
   window.commands=[];window.failOut=false;window.holdWrite=false;window.inBits='1100000000000000';window.outBits='110000000000000000000000';
   window.NativeLab={ready(){},chooseUsb(){},disconnect(){},copyLog(){},request(id,cmd){
     commands.push(cmd);
     const result=cmd==='IN?'?['IN='+inBits]:cmd==='OUT?'?(failOut?['Comando desconhecido']:['OUT='+outBits]):cmd.startsWith('OUT:')?['OUT='+cmd.slice(4)]:['OK'];
     if(holdWrite&&cmd.startsWith('OUT:')){window.releaseWrite=()=>LabHost.reply({id,ok:true,lines:result});return;}
     setTimeout(()=>LabHost.reply({id,ok:true,lines:result}),10);
   }};
 });
 await page.goto('file://'+process.cwd()+'/lab/index.html');
 const connect=()=>page.evaluate(()=>LabHost.state({connected:true,opening:false,nativeUsb:true,nativeVersion:'1.0.4',baud:115200,ending:'LF',version:'0.5.6',message:'USB conectado',sha:'abc'}));
 const disconnect=()=>page.evaluate(()=>LabHost.state({connected:false,opening:false,message:'USB desconectado',version:'0.5.6',sha:'abc'}));
 await connect();
 await page.waitForFunction(()=>document.querySelectorAll('#outputs button.on').length===2&&document.querySelectorAll('#inputs .active').length===2);
 assert.deepEqual(await page.evaluate(()=>commands.slice(0,2)),['IN?','OUT?']);
 assert.equal(await page.evaluate(()=>commands.some(c=>c.startsWith('OUT:'))),false);
 assert.equal(await page.locator('#outputs button.unknown').count(),0);
 assert.equal(await page.locator('#outputs button.on').count(),2);
 assert.deepEqual(await page.locator('#inputs .active .led-number').allTextContents(),['15','16']);
 assert.deepEqual(await page.locator('#outputs button.on .led-number').allTextContents(),['39','40']);
 assert.equal(await page.locator('#inputs .led').last().getAttribute('aria-label'),'Entrada 16: ligada');
 assert.equal(await page.locator('#outputs button').first().getAttribute('aria-label'),'Saída 17: desligada');
 assert.equal(await page.locator('#outputs button').last().getAttribute('aria-label'),'Saída 40: ligada');
 // Validar todos os 16 bits individualmente: posição original j -> LED 16-j.
 for(let j=0;j<16;j++){
   await page.evaluate(j=>{window.inBits='0'.repeat(j)+'1'+'0'.repeat(15-j);},j);
   await page.waitForFunction(j=>[...document.querySelectorAll('#inputs .active .led-number')].map(x=>Number(x.textContent)).join(',')===String(16-j),j);
 }
 await page.evaluate(()=>{window.inBits='1100000000000000';});
 await page.waitForFunction(()=>document.querySelectorAll('#inputs .active').length===2);
 await page.waitForFunction(()=>getComputedStyle(document.querySelector('#outputs button.on .led-glow')).opacity==='1'&&getComputedStyle(document.querySelector('#inputs .active .led-glow')).opacity==='1');
 assert.equal(await page.locator('#outputs button:not(.on) .led-glow').first().evaluate(x=>getComputedStyle(x).opacity),'0');
 assert.equal(await page.locator('#inputs .led:not(.active) .led-glow').first().evaluate(x=>getComputedStyle(x).opacity),'0');
 await page.evaluate(()=>window.holdWrite=true);
 await page.getByRole('button',{name:'Saída 18: desligada',exact:true}).click();
 await page.waitForFunction(()=>typeof window.releaseWrite==='function');
 assert.equal(await page.locator('#outputs button').nth(1).evaluate(b=>b.classList.contains('pending')&&!b.classList.contains('on')),true);
 await page.evaluate(()=>{holdWrite=false;releaseWrite();});
 await page.waitForFunction(()=>document.querySelectorAll('#outputs button.on').length===3);
 assert.ok(await page.evaluate(()=>commands.includes('OUT:110000000000000000000010')));
 assert.deepEqual(await page.locator('#outputs button.on .led-number').allTextContents(),['18','39','40']);
 // Verificar cada LED: o toque altera exatamente o bit inverso e aguarda a confirmação.
 let expected='110000000000000000000010';
 for(let i=0;i<24;i++){
   const bitIndex=23-i;
   expected=expected.slice(0,bitIndex)+(expected[bitIndex]==='1'?'0':'1')+expected.slice(bitIndex+1);
   await page.locator('#outputs button').nth(i).click();
   await page.waitForFunction(bits=>document.getElementById('outRaw').textContent==='OUT='+bits,expected);
   assert.equal(await page.locator('#outputs button').nth(i).evaluate(b=>b.classList.contains('on')),expected[bitIndex]==='1');
   const expectedIds=Array.from({length:24},(_,j)=>j).filter(j=>expected[23-j]==='1').map(j=>String(j+17));
   assert.deepEqual(await page.locator('#outputs button.on .led-number').allTextContents(),expectedIds);
   assert.equal(await page.evaluate(()=>commands.filter(c=>c.startsWith('OUT:')).at(-1)),'OUT:'+expected);
 }
 await disconnect();
 await page.waitForFunction(()=>document.querySelectorAll('#outputs button.unknown').length===24&&document.querySelectorAll('#inputs .unknown').length===16);
 await page.evaluate(()=>{window.failOut=true;window.commands=[];});
 await connect();
 await page.waitForFunction(()=>document.getElementById('outState').textContent==='Sem sincronismo'&&commands.includes('OUT?'));
 assert.equal(await page.locator('#outputs button.unknown').count(),24);
 assert.equal(await page.locator('#outputs button.on').count(),0);
 assert.equal(await page.locator('#outputs button:disabled').count(),24);
 assert.equal(await page.evaluate(()=>commands.some(c=>c.startsWith('OUT:'))),false);
 assert.deepEqual(errors,[]);
 await page.close();
 console.log('Sincronização inicial IN?/OUT?, confirmação, desconexão e resposta OUT? inválida: OK.');

 console.log('Layout sem estouro de controles nas seis dimensões testadas.');

 // Autoteste com ponte simulada: respostas físicas em loopback, divergência e parada.
 const autoPage=await browser.newPage({viewport:{width:412,height:650}});
 const autoErrors=[];autoPage.on('pageerror',e=>autoErrors.push(e.message));
 autoPage.on('dialog',d=>d.accept());
 await autoPage.addInitScript(()=>{
   window.autoCommands=[];window.autoModel='P7';window.autoBits='0'.repeat(24);
   window.autoFault=false;window.autoAck='LOW';window.autoHold=false;
   window.NativeLab={ready(){},chooseUsb(){},disconnect(){},copyLog(){},request(id,cmd){
     autoCommands.push(cmd);let lines;
     if(cmd==='MODEL?')lines=['MODEL='+autoModel];
     else if(cmd.startsWith('MODEL:')){autoModel=cmd.slice(6);lines=['OK'];}
     else if(cmd==='ACK?')lines=['ACK:'+autoAck];
     else if(cmd==='OUT?')lines=['OUT='+autoBits];
     else if(cmd.startsWith('OUT:')){autoBits=cmd.slice(4);lines=['OUT='+autoBits];}
     else if(cmd==='IN?'){const b=autoBits.slice(0,16);lines=['IN='+(autoFault?(b[0]==='1'?'0':'1')+b.slice(1):b)];}
     else lines=['ERROR'];
     const reply=()=>LabHost.reply({id,ok:true,lines});
     if(autoHold&&cmd.startsWith('OUT:')&&autoBits!=='0'.repeat(24)){window.autoRelease=reply;return;}
     setTimeout(reply,2);
   }};
 });
 await autoPage.goto('file://'+process.cwd()+'/lab/index.html');
 await autoPage.evaluate(()=>LabHost.state({connected:true,opening:false,nativeUsb:true,nativeVersion:'1.0.4',baud:115200,ending:'LF',version:'0.5.8',message:'USB conectado',sha:'abc'}));
 await autoPage.waitForFunction(()=>!document.querySelector('#outRead').disabled);
 await autoPage.locator('[data-page="auto"]').click();
 await autoPage.locator('[data-auto-part="test"]').click();
 await autoPage.locator('#autotestDelay').fill('25');
 await autoPage.locator('#autotestMode').selectOption('full');
 await autoPage.locator('#runProgram').click();
 await autoPage.waitForFunction(()=>document.querySelector('#autotestProgress').textContent.includes('68/68 · Concluído'),null,{timeout:30000});
 assert.match(await autoPage.locator('#autotestReport').textContent(),/MODELO P2: APROVADO NO LOOPBACK/);
 assert.match(await autoPage.locator('#autotestReport').textContent(),/MODELO P12: APROVADO NO LOOPBACK/);
 assert.match(await autoPage.locator('#autotestReport').textContent(),/8\/8 confirmações da API/);

 assert.equal(await autoPage.locator('#kanban [data-card][data-status="pass"]').count(),6);
 assert.equal(await autoPage.locator('#kanbanInputGrid [data-status="pass"]').count(),16);
 assert.equal(await autoPage.locator('#kanbanOutputGrid [data-status="api"]').count(),8);
 assert.equal(await autoPage.locator('#kanbanSummary').getAttribute('data-status'),'pass');
 await autoPage.locator('#kanbanInputGrid [data-channel="in:1"]').click();
 assert.match(await autoPage.locator('#kanbanDetail').textContent(),/50\/50 padrões/);
 await autoPage.locator('#showTechnical').click();assert.ok(await autoPage.locator('#autotestReport').isVisible());
 await autoPage.locator('#showKanban').click();assert.ok(await autoPage.locator('#kanban').isVisible());
 assert.equal(await autoPage.evaluate(()=>autoBits),'0'.repeat(24));
 assert.deepEqual(await autoPage.evaluate(()=>autoCommands.filter(x=>x.startsWith('MODEL:'))),['MODEL:P2','MODEL:P6','MODEL:P7','MODEL:P12']);
 await autoPage.evaluate(()=>{window.autoFault=true;});
 await autoPage.locator('#autotestMode').selectOption('inputs');
 await autoPage.locator('#runProgram').click();
 await autoPage.waitForFunction(()=>document.querySelector('#autotestProgress').textContent.includes('35/35 · Concluído com falhas'),null,{timeout:30000});
 assert.match(await autoPage.locator('#autotestReport').textContent(),/Entradas com divergência: 16/);

 assert.equal(await autoPage.locator('#kanbanInputGrid [data-status="fail"]').count(),1);
 assert.equal(await autoPage.locator('#kanbanInputGrid [data-status="pass"]').count(),15);
 assert.equal(await autoPage.locator('#kanban [data-card="inputs"]').getAttribute('data-status'),'fail');
 await autoPage.locator('#kanbanInputGrid [data-channel="in:16"]').click();
 assert.match(await autoPage.locator('#kanbanDetail').textContent(),/OUT 40 → IN 16/);
 assert.equal(await autoPage.evaluate(()=>autoBits),'0'.repeat(24));
 await autoPage.evaluate(()=>{window.autoFault=false;window.autoAck='HIGH';window.autoCommands=[];});
 await autoPage.locator('#autotestMode').selectOption('ack');
 await autoPage.locator('#runProgram').click();
 await autoPage.waitForFunction(()=>document.querySelector('#autotestProgress').textContent.includes('1/1 · Concluído com falhas'));

 assert.equal(await autoPage.locator('#kanban [data-card="ack"]').getAttribute('data-status'),'fail');
 assert.equal(await autoPage.locator('#kanbanSummary').getAttribute('data-status'),'fail');
 assert.equal(await autoPage.evaluate(()=>autoCommands.some(x=>x.startsWith('OUT:')||x.startsWith('MODEL:'))),false);
 await autoPage.evaluate(()=>{window.autoAck='LOW';window.autoHold=true;window.autoCommands=[];});
 await autoPage.locator('#autotestMode').selectOption('outputs');
 await autoPage.locator('#runProgram').click();
 await autoPage.waitForFunction(()=>typeof autoRelease==='function');
 await autoPage.locator('#stopProgram').click();
 await autoPage.evaluate(()=>{window.autoHold=false;autoRelease();});
 await autoPage.waitForFunction(()=>document.querySelector('#autotestProgress').textContent.includes('Parado pelo operador'));

 assert.equal(await autoPage.locator('#kanbanOutputGrid [data-status="api"]').count(),0);
 assert.equal(await autoPage.locator('#kanbanOutputGrid [data-status="interrupted"]').count(),1);
 assert.equal(await autoPage.locator('#kanbanSummary').getAttribute('data-status'),'interrupted');
 assert.equal(await autoPage.evaluate(()=>autoBits),'0'.repeat(24));
 assert.equal(await autoPage.evaluate(()=>autoCommands.filter(x=>x.startsWith('OUT:')&&x!=='OUT:'+'0'.repeat(24)).length),1);
 assert.deepEqual(autoErrors,[]);
 await autoPage.close();
}finally{await browser.close();}
