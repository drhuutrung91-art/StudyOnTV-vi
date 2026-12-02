export function parseQuestionText(text:string):any[]{
 const normalized=text.replace(/\r/g,'').replace(/^\uFEFF/,'').trim();
 if(!normalized)throw new Error('Tài liệu không có chữ để trích xuất; với PDF dạng quét vui lòng chuyển sang văn bản trước.');
 const chunks=normalized.split(/\n(?=\s*(?:(?:câu|bài)\s*\d+[.:)]|\d+[.)])\s*)/i).filter(Boolean);
 const questions:any[]=[];const failures:number[]=[];
 chunks.forEach((chunk,index)=>{
  const answer=chunk.match(/(?:^|\n)\s*(?:Đáp án tham khảo|Đáp án đúng|Đáp án|Answer|Key)\s*:\s*([^\n]+)/i);
  if(!answer){failures.push(index+1);return;}
  const body=chunk.slice(0,answer.index).replace(/^\s*(?:(?:câu|bài)\s*\d+[.:)]|\d+[.)])\s*/i,'').trim();
  const tip=chunk.match(/(?:^|\n)\s*(?:Giải thích|Lời giải|Hướng dẫn|Explanation|Tip)\s*:\s*([\s\S]*)/i);
  const pattern=/(?:^|\n|\s{1,})([A-H])[.:)]\s*/g;
  const matches=[...body.matchAll(pattern)];
  const raw=answer[1].trim();
  const rawLower=raw.toLowerCase();
  const q:any={q:body,difficulty:2,tip:tip?.[1].trim()||''};
  if(matches.length>=2){
   q.q=body.slice(0,matches[0].index).trim();
   q.a=matches.map((m,i)=>body.slice((m.index||0)+m[0].length,matches[i+1]?.index??body.length).trim());
   const letters=raw.toUpperCase().replace(/[\s,;]/g,'');
   if(!/^[A-H]+$/.test(letters)){failures.push(index+1);return;}
   const indices=[...new Set(letters.split('').map(letter=>matches.findIndex(m=>m[1]===letter)))];
   if(indices.some(i=>i<0)){failures.push(index+1);return;}
   q.type=indices.length>1?'multiple':'single';
   if(q.type==='multiple')q.correctIndices=indices;else q.k=indices[0];
  }else if(['đúng','sai','đ','s','true','false','√','×'].includes(rawLower)){
   q.type='boolean';q.a=['Đúng','Sai'];q.k=['đúng','đ','true','√'].includes(rawLower)?0:1;
  }else {q.type='text';q.answers=raw.split('|').map(s=>s.trim()).filter(Boolean);}
  if(!q.q){failures.push(index+1);return;}questions.push(q);
 });
 if(failures.length)throw new Error(`Đoạn số ${failures.slice(0,5).join(', ')} không thể nhận diện. Mỗi câu vui lòng dùng định dạng "Câu 1. Đề bài" hoặc "1. Đề bài", lựa chọn A./B., "Đáp án: A" (nhiều đáp án ghi AB, điền khuyết ghi trực tiếp đáp án), "Giải thích: ...". Bạn có thể chỉnh sửa rồi phân tích lại.`);
 if(!questions.length)throw new Error('Không nhận diện được câu hỏi nào, vui lòng kiểm tra định dạng tài liệu.');
 return questions;
}

/** Tương thích Android WebView phiên bản cũ (Chrome < 76 thiếu Blob.text / arrayBuffer) */
export function readFileText(file:File):Promise<string>{
 if(typeof file.text==='function')return file.text();
 return new Promise((resolve,reject)=>{
  const reader=new FileReader();
  reader.onload=()=>resolve(typeof reader.result==='string'?reader.result:'');
  reader.onerror=()=>reject(new Error('Đọc tệp thất bại, vui lòng thử lại'));
  reader.readAsText(file);
 });
}

export function readFileArrayBuffer(file:File):Promise<ArrayBuffer>{
 if(typeof file.arrayBuffer==='function')return file.arrayBuffer();
 return new Promise((resolve,reject)=>{
  const reader=new FileReader();
  reader.onload=()=>resolve(reader.result instanceof ArrayBuffer?reader.result:new ArrayBuffer(0));
  reader.onerror=()=>reject(new Error('Đọc tệp thất bại, vui lòng thử lại'));
  reader.readAsArrayBuffer(file);
 });
}

export async function extractDocument(file:File):Promise<string>{
 const extension=file.name.split('.').pop()?.toLowerCase();
 if(extension==='doc'){
  throw new Error('Chưa hỗ trợ định dạng .doc cũ, vui lòng lưu thành .docx hoặc PDF trong Word / WPS, hoặc sao chép trực tiếp văn bản câu hỏi để dán.');
 }
 if(extension==='docx'){
  const mammoth=await import('mammoth/mammoth.browser');
  const result=await mammoth.extractRawText({arrayBuffer:await readFileArrayBuffer(file)});
  return result.value;
 }
 if(extension==='pdf'){
  const pdf=await import('pdfjs-dist');
  const worker=await import('pdfjs-dist/build/pdf.worker.min.mjs?url');
  pdf.GlobalWorkerOptions.workerSrc=worker.default;
  const document=await pdf.getDocument({data:new Uint8Array(await readFileArrayBuffer(file)),isEvalSupported:false}).promise;
  try{
   if(document.numPages>150)throw new Error('Tài liệu vượt quá 150 trang, vui lòng tách nhỏ để nhập.');
   const pages:string[]=[];
   for(let page=1;page<=document.numPages;page++){
    const content=await(await document.getPage(page)).getTextContent();
    pages.push(content.items.map((item:any)=>item.str+(item.hasEOL?'\n':' ')).join(''));
   }
   return pages.join('\n');
  }finally{await document.destroy();}
 }
 return (await readFileText(file)).replace(/^\uFEFF/,'');
}
