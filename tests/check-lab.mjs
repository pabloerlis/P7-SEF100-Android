import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const html=fs.readFileSync('lab/index.html','utf8');
assert.match(html,/<meta name="sef100-lab-bridge" content="1">/);
assert.match(html,/<meta name="sef100-lab-version" content="[0-9]+\.[0-9]+\.[0-9]+">/);
const scripts=[...html.matchAll(/<script id="([^"]+)">([\s\S]*?)<\/script>/g)];
assert.equal(scripts.length,2);
for(const [,name,src] of scripts)new vm.Script(src,{filename:name+'.js'});
const ctx=vm.createContext({});
vm.runInContext(scripts[0][2]+'\nthis.P=Protocol;',ctx);
const P=ctx.P,z='0'.repeat(24),a='01'.repeat(12);
assert.equal(P.bits(['IN=0000000000000000'],'IN',16),'0'.repeat(16));
assert.equal(P.bits(['IN=000000000000000'],'IN',16),null);
assert.equal(P.bits(['IN=0000000000000000','IN=1111111111111111'],'IN',16),null);
assert.equal(P.confirm(['OUT='+a],a),true);
assert.equal(P.confirm(['OUT='+z],a),false);
assert.equal(P.out(a),'OUT:'+a);
assert.throws(()=>P.out('1'));
assert.throws(()=>P.validate('MODE:JSON'));
assert.throws(()=>P.validate('RELE:OFF'));
assert.equal(P.pattern('walk').length,24);
assert.equal(P.pattern('walk')[23],z.slice(1)+'1');
assert.equal(P.pattern('zero')[0],'0'+'1'.repeat(23));
assert.equal(P.parse('OUT:'+a+' | OUT='+a+'\nWAIT 100').length,2);
assert.throws(()=>P.parse('OUT:1 | OK'));
assert.equal(P.metrics(['24 V; 185 mA; 4.4 W']).a,185);
assert.equal(P.metrics(['24 V 5 V']).v,null);
assert.equal(P.metrics(['185']).a,null);
console.log('Protocolo TEXTO, padrões, programas e sintaxe JS: OK');

vm.runInContext('this.A=AutoTest;',ctx);
const A=ctx.A;
assert.equal(A.plan('full').length,68);
assert.equal(A.plan('models').filter(x=>x.kind==='model').map(x=>x.model).join(','),'P2,P6,P7,P12');
assert.equal(A.plan('ack').length,1);
assert.equal(A.plan('inputs').filter(x=>x.kind==='loop').length,34);
for(const x of A.plan('full').filter(x=>x.kind==='loop'))assert.equal(x.bits.slice(16),'00000000');
for(const [i,x] of A.plan('outputs').filter(x=>x.kind==='output').entries())assert.equal(x.bits,'0'.repeat(16+i)+'1'+'0'.repeat(7-i));
for(let i=0;i<16;i++){
 const b='0'.repeat(i)+'1'+'0'.repeat(15-i);
 const x=A.differences('0'.repeat(16),b)[0];
 assert.equal(x.input,16-i);assert.equal(x.output,40-i);
}
assert.equal(A.expected('10'.repeat(8)+'0'.repeat(8),'direct'),'10'.repeat(8));
assert.equal(A.expected('10'.repeat(8)+'0'.repeat(8),'inverted'),'01'.repeat(8));
assert.equal(A.ack(['ACK:LOW','ACK=HIGH']),null);
assert.equal(A.ack(['ACKn=LOW']),'LOW');
assert.equal(A.model(['MODEL=P2','P7']),null);
assert.equal(A.model(['MODEL:P12']),'P12');
console.log('Plano de autoteste, polaridade e mapeamento físico: OK');

vm.runInContext('this.B=TestBoard;',ctx);
const B=ctx.B,boardSteps=A.plan('full'),board=B.create('full',boardSteps);
assert.equal(board.loopTotal,50);assert.equal(board.ackTotal,5);
B.ackStart(board,'Inicial');B.ackResult(board,'LOW');
for(const [i,step] of boardSteps.entries()){
 B.begin(board,step,i);
 if(step.kind==='model'){B.ackStart(board,step.model);B.ackResult(board,'LOW');}
 if(step.kind==='loop'){const ex=A.expected(step.bits,'direct');B.loop(board,step,ex,ex,[],null);}
 B.end(board,step,i+1);
}
B.finish(board,'Concluído','','OUT=24 zeros confirmado',10,false);
assert.ok(Object.values(board.cards).every(c=>c.status==='pass'));
assert.ok(board.outputs.every(x=>x.status==='api'));
assert.ok(board.inputs.every(x=>B.inputStatus(board,x)==='pass'));
const part=B.create('inputs',A.plan('inputs')),first=A.plan('inputs')[0];
B.begin(part,first,0);const ex=A.expected(first.bits,'direct'),actual='1'+ex.slice(1);
B.loop(part,first,ex,actual,A.differences(ex,actual),'P7');B.end(part,first,1);
B.finish(part,'Parado pelo operador','','Não confirmado',1,true);
assert.equal(B.inputStatus(part,part.inputs[15]),'fail');
assert.equal(B.inputStatus(part,part.inputs[0]),'interrupted');
const ackBoard=B.create('ack',A.plan('ack'));B.ackStart(ackBoard,'Atual');B.ackResult(ackBoard,'HIGH');
assert.equal(ackBoard.cards.ack.status,'fail');
console.log('Kanban: aprovação, API, divergência e interrupção sem falsos positivos: OK');
