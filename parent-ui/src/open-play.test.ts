// Ngân hàng mẫu là khuôn chuẩn cho phụ huynh và AI tham khảo: phải nhập nguyên vẹn được, không thiếu trường hay dạng câu hỏi.
// Ràng buộc khớp với kiểm tra trong LocalStore.upsertQuestion phía Android; khi đổi quy tắc cần cập nhật đồng bộ cả hai bên.
import assert from 'node:assert/strict';
import {readdirSync,readFileSync} from 'node:fs';

const bank:any=JSON.parse(readFileSync(new URL('../../data/banks/open-play.json',import.meta.url),'utf8'));
const types=['single','multiple','boolean'];
const languages=['','vi-VN','zh-CN','zh-HK','zh-TW','en-US','en-GB'];

assert.equal(bank.version,2);
assert.ok(Array.isArray(bank.items)&&bank.items.length>=1&&bank.items.length<=5000);
const covered=new Set<string>(),stems=new Set<string>(),subjects=new Set<string>();
for(const item of bank.items){
 const type=item.type||'single';
 const where=`Câu «${String(item.q).slice(0,20)}»`;
 assert.ok(types.includes(type),`${where} có dạng câu không hỗ trợ: ${type}`);
 assert.equal(typeof item.q,'string');
 assert.ok(item.q.trim().length>0&&item.q.length<=5000,`${where} thiếu đề bài hoặc quá dài`);
 assert.ok(!/<[a-z\/]/i.test(item.q),`${where} đề bài không được chứa HTML`);
 covered.add(type);
 const options=type==='boolean'?['Đúng','Sai']:item.a;
 assert.ok(Array.isArray(options)&&options.length>=2&&options.length<=8,`${where} cần có từ 2–8 lựa chọn`);
 assert.ok(options.every((o:any)=>typeof o==='string'&&o.trim()),`${where} lựa chọn không được rỗng`);
 const indices=type==='multiple'?item.correctIndices:[item.k];
 assert.ok(Array.isArray(indices)&&indices.length>0,`${where} thiếu đáp án đúng`);
 for(const index of indices)assert.ok(Number.isInteger(index)&&index>=0&&index<options.length,`${where} chỉ số đáp án vượt quá số lựa chọn`);
 const difficulty=item.difficulty??2;
 assert.ok(Number.isInteger(difficulty)&&difficulty>=1&&difficulty<=5,`${where} độ khó phải từ 1–5 sao`);
 if(item.bank!==undefined)assert.ok(item.bank.trim().length>=1&&item.bank.trim().length<=64,`${where} độ dài tên bộ đề không hợp lệ`);
 if(item.language!==undefined)assert.ok(languages.includes(item.language),`${where} ngôn ngữ đọc không nằm trong danh sách cho phép`);
 for(const key of ['image','audio'])if(item[key])assert.match(item[key],/^https?:\/\//,`${where} ${key} phải là liên kết http(s)`);
 assert.equal(item.id,undefined,`${where} ngân hàng mẫu không nên ghi sẵn id để tránh ghi đè lẫn nhau`);
 assert.ok(!stems.has(item.q),`${where} bị trùng đề bài`);
 stems.add(item.q);
 if(item.subject)subjects.add(item.subject);
}
for(const type of types)assert.ok(covered.has(type),`Ngân hàng mẫu thiếu dạng câu ${type}`);
assert.ok(subjects.size>=5,`Ngân hàng mẫu có quá ít môn học: ${[...subjects].join(', ')}`);

// Không cho phép tồn tại câu điền từ (text) hay tự luận (subjective) trong bất kỳ kho bộ đề nào
const dataFiles=[
 new URL('../../data/seed.json',import.meta.url),
 new URL('../../data/lop2-vietnam.json',import.meta.url),
 ...readdirSync(new URL('../../data/banks/',import.meta.url))
  .filter(f=>f.endsWith('.json')&&f!=='index.json')
  .map(f=>new URL(`../../data/banks/${f}`,import.meta.url)),
];
for(const fileUrl of dataFiles){
 const parsed:any=JSON.parse(readFileSync(fileUrl,'utf8'));
 const items:any[]=Array.isArray(parsed)?parsed:(parsed.items||[]);
 for(const item of items){
  const t=item.type||'single';
  assert.ok(types.includes(t),`${fileUrl.pathname}: câu «${String(item.q).slice(0,24)}» vẫn mang dạng ${t}`);
 }
}
console.log(`PASS open-play.json (${bank.items.length} câu, ${types.length} dạng câu hỏi, ${subjects.size} môn học)`);
