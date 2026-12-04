// Nhập ngân hàng câu hỏi ngoài: tên trường, cách ghi đáp án, lựa chọn khác nhau đều phải chuẩn hóa về q / a / k của dự án.
// Câu lỗi chỉ tự bỏ qua kèm số thứ tự, không làm cả lô báo lỗi chung chung.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {normalizeBank,parseBankJson} from './question-import.ts';

// 离线种子和在线源必须共享稳定 ID，防止首次自动同步把 240 道题翻倍。
const seed:any[]=JSON.parse(readFileSync(new URL('../../data/seed.json',import.meta.url),'utf8'));
const official:any=JSON.parse(readFileSync(new URL('../../data/lop2-vietnam.json',import.meta.url),'utf8'));
assert.equal(seed.length,240);
assert.equal(new Set(seed.map(q=>q.id)).size,240);
assert(seed.every(q=>typeof q.id==='string'&&q.id.length>0));
assert.deepEqual(official.items,seed);
assert.deepEqual(normalizeBank(official).items.map(q=>q.id),seed.map(q=>q.id));

// 1. Ngân hàng mẫu của dự án đi qua nguyên vẹn (JSON xuất ra nhập lại không bị sai lệch)
const bank:any=JSON.parse(readFileSync(new URL('../../data/banks/open-play.json',import.meta.url),'utf8'));
const own=normalizeBank(bank);
assert.equal(own.total,bank.items.length);
assert.deepEqual(own.issues,[]);
for(let i=0;i<bank.items.length;i++){
 const before=bank.items[i],after=own.items[i];
 assert.equal(after.q,before.q);
 assert.equal(after.type,before.type);
 assert.equal(after.difficulty,before.difficulty??2);
 // Câu Đúng/Sai cố định lựa chọn ['Đúng', 'Sai'], trong file ngân hàng có thể bỏ qua
 assert.deepEqual(after.a,before.a??(before.type==='boolean'?['Đúng','Sai']:undefined));
 assert.equal(after.k,before.k);
 assert.deepEqual(after.correctIndices,before.correctIndices);
 assert.deepEqual(after.answers,before.answers);
 assert.equal(after.modelAnswer,before.modelAnswer);
 assert.equal(after.subject,before.subject);
 assert.equal(after.bank,before.bank);
 assert.equal(after.tip,before.tip);
 assert.equal(after.language,before.language??undefined);
}

// 2. Tên trường tiếng Việt
assert.deepEqual(normalizeBank([{'Câu hỏi':'Thủ đô của Việt Nam là gì?','Lựa chọn':['Hà Nội','Huế','Đà Nẵng'],'Đáp án':'A','Dạng câu':'Trắc nghiệm 1 đáp án','Giải thích':'Thủ đô là Hà Nội','Độ khó':1}]).items[0],
 {q:'Thủ đô của Việt Nam là gì?',type:'single',difficulty:1,a:['Hà Nội','Huế','Đà Nẵng'],k:0,tip:'Thủ đô là Hà Nội'});

// 3. Tên trường tiếng Anh + lựa chọn dạng object, tự suy luận dạng câu khi không ghi type
assert.equal(normalizeBank([{question:'2 + 2 = ?',options:[{text:'3'},{text:'4'}],answer:'B'}]).items[0].k,1);

// 4. Đánh số từ 1 (có đáp án bằng tổng số lựa chọn thì chắc chắn bắt đầu từ 1)
const oneBased=normalizeBank([{question:'a',options:['x','y','z'],answer:3},{question:'b',options:['x','y'],answer:1}]).items;
assert.deepEqual(oneBased.map(q=>q.k),[2,0]);

// 5. Đánh số từ 0 (xuất hiện 0 thì tính từ 0)
const zeroBased=normalizeBank([{question:'a',options:['x','y'],answer:0},{question:'b',options:['x','y'],answer:1}]).items;
assert.deepEqual(zeroBased.map(q=>q.k),[0,1]);

// 6. Nhiều đáp án: chữ cái, dấu phẩy, viết liền đều nhận
for(const answer of ['A;C','AC','A,C','a c'])assert.deepEqual(normalizeBank([{question:'Chọn số chẵn',options:['1','2','3','4'],answer}]).items[0].correctIndices,[0,2],`Cách ghi đáp án: ${answer}`);

// 7. Câu Đúng/Sai
assert.equal(normalizeBank([{'Câu hỏi':'Trái Đất hình tròn','Đáp án':'Đúng'}]).items[0].k,0);
assert.equal(normalizeBank([{'Câu hỏi':'Trái Đất hình vuông','Đáp án':'×'}]).items[0].k,1);
assert.equal(normalizeBank([{'Câu hỏi':'Mặt Trời mọc ở hướng Đông','Đáp án':true}]).items[0].type,'boolean');

// 8. Câu điền khuyết: nhiều đáp án chấp nhận
assert.deepEqual(normalizeBank([{'Câu hỏi':'Thủ đô Việt Nam','Đáp án':'Hà Nội|Ha Noi'}]).items[0].answers,['Hà Nội','Ha Noi']);

// 9. Lựa chọn có tiền tố "A.", đề bài có thẻ HTML
const messy=normalizeBank([{'Câu hỏi':'<p>1 + 1 = ?</p>','Lựa chọn':['A. 1','B. 2'],'Đáp án':'B'}]).items[0];
assert.equal(messy.q,'1 + 1 = ?');
assert.deepEqual(messy.a,['1','2']);

// 10. Câu lỗi chỉ tự bỏ qua và báo đúng số thứ tự
const mixed=normalizeBank([
 {question:'Câu nhập được',options:['Đúng','Sai'],answer:'A'},
 {name:'Thiếu đề bài'},
 {question:'Không có lựa chọn lẫn đáp án'},
 {'Câu hỏi':'Cũng nhập được','Đáp án':'Đáp án điền khuyết'}
]);
assert.equal(mixed.items.length,2);
assert.deepEqual(mixed.issues.map(i=>i.index),[2,3]);
assert.match(mixed.issues[0].reason,/đề bài/i);
assert.match(mixed.issues[1].reason,/lựa chọn và đáp án/);

// 11. Các lớp bọc JSON phổ biến
assert.equal(normalizeBank({version:2,items:[{question:'a',options:['x','y'],answer:'A'}]}).items.length,1);
assert.equal(normalizeBank({data:{questions:[{question:'a',options:['x','y'],answer:'A'}]}}).items.length,1);
const banks=normalizeBank({banks:[{name:'Toán lớp 3',questions:[{question:'a',options:['x','y'],answer:'A'},{question:'b',options:['x','y'],answer:'B'}]}]});
assert.deepEqual(banks.items.map(q=>q.bank),['Toán lớp 3','Toán lớp 3']);

// 12. Truyền vào một đối tượng đơn lẻ (không phải mảng) vẫn nhập được
assert.equal(normalizeBank({question:'a',options:['x','y'],answer:'A'}).items.length,1);

// 13. Phân tích JSON, JSONL và thông báo lỗi
assert.equal(parseBankJson('[{"q":"a"}]').length,1);
assert.equal(parseBankJson('{"q":"a"}\n{"q":"b"}').length,2);
assert.throws(()=>parseBankJson('{oops'),/JSON/);

// 14. Dạng câu sai phải báo rõ tên dạng đó, không âm thầm đổi thành chọn 1
assert.match(normalizeBank([{question:'a',options:['x','y'],answer:'A',type:'Sắp xếp'}]).issues[0].reason,/Sắp xếp/);

// 15. Lựa chọn tách thành optionA / optionB, đáp án ghi nguyên văn lựa chọn
const lettered=normalizeBank([{question:'Thủ đô Việt Nam',optionA:'Hà Nội',optionB:'Huế',optionC:'Đà Nẵng',answer:'A. Hà Nội'}]).items[0];
assert.deepEqual(lettered.a,['Hà Nội','Huế','Đà Nẵng']);
assert.equal(lettered.k,0);

// 16. Trường ngôn ngữ: giữ giá trị hợp lệ, giá trị lạ chuyển về theo hệ thống
assert.equal(normalizeBank([{question:'a',options:['x','y'],answer:'A',language:'vi_VN'}]).items[0].language,'vi-VN');
assert.equal(normalizeBank([{question:'a',options:['x','y'],answer:'A',language:'zh_TW'}]).items[0].language,'zh-TW');
assert.equal(normalizeBank([{question:'a',options:['x','y'],answer:'A',language:'klingon'}]).items[0].language,'');

// 17. Khứ hồi xuất -> nhập lại: giữ xuống dòng rich text, tối đa 4 ảnh, lựa chọn chỉ có ảnh và trạng thái tạm dừng enabled: false
const roundTripInput={
 version:2,
 items:[
  {
   id:'q-rich-1',
   type:'single',
   q:'Đọc các dữ kiện sau:\r\n- **An** hơn **Bình** 2 tuổi\r\n- ==Tổng số tuổi hai bạn== là $18$',
   a:['','',''],
   optionImages:['data:image/webp;base64,AAA','data:image/webp;base64,BBB','/api/media/opt-c.webp'],
   k:1,
   difficulty:3,
   tip:'Các bước giải:\n- Gọi tuổi Bình là $x$\n- Ta có $2x+2=18$',
   images:['/api/media/1.webp','https://example.com/2.png','data:image/jpeg;base64,333','https://example.com/4.png','https://example.com/5-ignored.png'],
   enabled:false
  },
  {
   id:'q-subj-1',
   type:'subjective',
   q:'Chứng minh định lý Py-ta-go:\n- Vẽ tam giác vuông\n- Viết các bước suy luận',
   modelAnswer:'Bước 1: Dựng hình vuông\r\nBước 2: Đẳng thức diện tích $a^2+b^2=c^2$',
   rubric:'Vẽ đúng hình 40 điểm\nChứng minh chặt chẽ 60 điểm',
   difficulty:4,
   enabled:true
  }
 ]
};
const roundTrip=normalizeBank(parseBankJson(JSON.stringify(roundTripInput)));
assert.deepEqual(roundTrip.issues,[]);
assert.equal(roundTrip.items.length,2);
const rt0=roundTrip.items[0];
assert.equal(rt0.q,'Đọc các dữ kiện sau:\n- **An** hơn **Bình** 2 tuổi\n- ==Tổng số tuổi hai bạn== là $18$');
assert.deepEqual(rt0.a,['','','']);
assert.deepEqual(rt0.optionImages,['data:image/webp;base64,AAA','data:image/webp;base64,BBB','/api/media/opt-c.webp']);
assert.equal(rt0.k,1);
assert.equal(rt0.tip,'Các bước giải:\n- Gọi tuổi Bình là $x$\n- Ta có $2x+2=18$');
assert.equal(rt0.images.length,4);
assert.equal(rt0.image,'/api/media/1.webp');
assert.equal(rt0.enabled,false);

const rt1=roundTrip.items[1];
assert.equal(rt1.q,'Chứng minh định lý Py-ta-go:\n- Vẽ tam giác vuông\n- Viết các bước suy luận');
assert.equal(rt1.modelAnswer,'Bước 1: Dựng hình vuông\nBước 2: Đẳng thức diện tích $a^2+b^2=c^2$');
assert.equal(rt1.rubric,'Vẽ đúng hình 40 điểm\nChứng minh chặt chẽ 60 điểm');
assert.equal(rt1.enabled,undefined);

// 18. Văn bản nghe (TTS): nhận cả tên trường tiếng Việt; nếu có cùng lúc audio thì ưu tiên văn bản nghe vì thiết bị không nhận cả hai
const listenItem=normalizeBank([{'Câu hỏi':'Nghe và chọn câu trả lời đúng.','Lựa chọn':['It is next to the bank.','By bus.'],'Đáp án':'A',
 'Văn bản nghe':'Where is the bookstore?','Âm thanh':'https://example.com/a.mp3','Số lần phát':3,'Bắt buộc phát':true}]).items[0];
assert.equal(listenItem.listen,'Where is the bookstore?');
assert.equal(listenItem.audio,undefined);
assert.equal(listenItem.listenTimes,3);
assert.equal(listenItem.listenRequired,true);
// Tốc độ đọc ngoài khoảng 0.7-1.5 sẽ bị loại để tránh lỗi xác thực toàn lô trên thiết bị
assert.equal(normalizeBank([{'Câu hỏi':'Nghe và chọn từ','Lựa chọn':['x','y'],'Đáp án':'B',listen:'sheep',listenRate:1.1}]).items[0].listenRate,1.1);
assert.equal(normalizeBank([{'Câu hỏi':'Nghe và chọn từ','Lựa chọn':['x','y'],'Đáp án':'B',listen:'sheep',listenRate:3}]).items[0].listenRate,undefined);

console.log('question-import tests passed');
