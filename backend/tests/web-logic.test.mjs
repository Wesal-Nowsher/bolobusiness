// Run with node logic.test.mjs. Extract the browser-independent ledger functions.
import fs from 'node:fs';import vm from 'node:vm';import assert from 'node:assert/strict';
const source=fs.readFileSync(new URL('../public/bolo.js',import.meta.url),'utf8').split('const el=')[0];
const ctx=vm.createContext({console,structuredClone});
vm.runInContext(source+`
globalThis.test={empty,validate,interpret,balance,match,active,customer,fils};
`,ctx);
const {empty,validate,interpret,balance,match,active,customer,fils}=ctx.test;
let d=empty();
assert.equal(fils('12.345'),12345);assert.equal(fils('12.3456'),null);assert.equal(fils(''),null);
let result=interpret(d,'Add 10 to Ahmad',{kind:'command',action:'add_order',customer:'Ahmad',description:'Account charge',amount:'10'},null);
assert.equal(result.changed,true);assert.equal(d.customers.length,1);assert.equal(balance(d,1),10000);
interpret(d,'Ahmad paid 2',{kind:'command',action:'add_payment',customer:'ahmad',amount:'2'},null);
assert.equal(d.customers.length,1);assert.equal(balance(d,1),8000);
assert.throws(()=>customer(d,'AHMAD','',true),/already exists/);
result=interpret(d,'Visa 8000 received 2500, Ali will pay later',{kind:'deal',service:'Visa',total:'8000',received:'2500',remainingFrom:'Ali'},null);
assert.equal(result.question,'Who was the deal agreed with?');assert.equal(d.orders.length,1);
d=validate(JSON.parse(JSON.stringify(d)));let m=active(d);assert(m.history.includes('Ali'));
result=interpret(d,'Salman paid, BHD',{kind:'deal',service:'Visa',total:'8000',received:'2500',agreedWith:'Salman',receivedFrom:'Salman',remainingFrom:'Ali',currency:'BHD',summary:'Visa deal'},m);
assert.equal(d.orders.length,2);assert.equal(d.payments.length,2);assert.equal(balance(d,2),5500000);assert.equal(active(d),undefined);assert(d.memories[0].summary.includes('expected from Ali'));
d.aliases.push({normalized:'sal',customerId:2});assert.equal(match(d,'SAL')[0],2);
assert.throws(()=>validate({...d,payments:[{...d.payments[0],customerId:999}]}),/Invalid payment/);
const bad=JSON.parse(JSON.stringify(d));bad.customers[0].token='not exported';assert.equal(validate(bad).customers[0].token,undefined);
const before=d.orders.length;result=interpret(d,'Other deal',{kind:'deal',service:'Other',total:'100',received:'0',agreedWith:'A',currency:'PKR'},null);assert.equal(d.orders.length,before);assert.match(result.message,/not posted/);
console.log('PASS: command direction, duplicate matching, payment calculation, pending conversation persistence, deal posting, alias, backup validation, non-BHD memory.');
