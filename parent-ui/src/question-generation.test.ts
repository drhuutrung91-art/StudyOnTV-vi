import assert from 'node:assert/strict';
import {generateQuestionCandidates} from './question-generation.ts';

const calls:string[]=[];
const expected={items:[{q:'1+1=?',a:['1','2'],k:1}],duplicates:0};
const result=await generateQuestionCandidates({topic:'Toán'},async(path,method)=>{
  calls.push(`${method||'GET'} ${path}`);
  return method==='POST'?{jobId:'job-1',state:'queued'}:{state:'done',result:expected};
});
assert.deepEqual(result,expected);
assert.deepEqual(calls,['POST /api/questions/generate','GET /api/questions/generate/job-1']);
assert.deepEqual(await generateQuestionCandidates({},async()=>expected),expected);
await assert.rejects(generateQuestionCandidates({},async(_path,method)=>method==='POST'?{jobId:'bad'}:{state:'failed',message:'Mô hình không khả dụng'}),/Mô hình không khả dụng/);
await assert.rejects(generateQuestionCandidates({},async(_path,method)=>method==='POST'?{jobId:'empty'}:{state:'done',result:{}}),/không hợp lệ/);
const controller=new AbortController();
let requests=0;
await assert.rejects(generateQuestionCandidates({},async()=>{
  requests++;controller.abort();return{jobId:'cancelled'};
},controller.signal),{name:'AbortError'});
assert.equal(requests,1);
console.log('PASS question generation: background result, legacy TV, failure, invalid result and cancelled polling');
