(function(){'use strict';
 var $=function(id){return document.getElementById(id);},bank,round=null,selected=[],feedback=false;
 var examples=[{id:'demo1',q:'2 + 3 = ?',a:['4','5','6'],k:1,type:'single',level:'Lớp 1',tip:'2 cộng 3 bằng 5.'},{id:'demo2',q:'Quả táo trong tiếng Anh là gì?',answers:['apple'],type:'text',level:'Lớp 1'},{id:'demo3',q:'Trái Đất quay quanh Mặt Trời.',a:['Đúng','Sai'],k:0,type:'boolean',level:'Lớp 2'}];
 function trim(s){return String(s==null?'':s).replace(/^\s+|\s+$/g,'');}
 function error(message){$('error').textContent=message||'';}
 function save(key,value){try{localStorage.setItem('sotv_practice_'+key,JSON.stringify(value));}catch(e){error('Bộ nhớ trình duyệt không khả dụng, vui lòng xuất bản sao lưu.');}}
 function load(key,fallback){try{return JSON.parse(localStorage.getItem('sotv_practice_'+key))||fallback;}catch(e){return fallback;}}
 bank=load('bank',examples);
 function levels(){var values=[];bank.forEach(function(q){if(q.level&&values.indexOf(q.level)<0)values.push(q.level);});$('level').innerHTML='<option value="">Tất cả khối lớp</option>';values.sort().forEach(function(value){var option=document.createElement('option');option.value=value;option.textContent=value;$('level').appendChild(option);});}
 function validate(items){if(!Array.isArray(items)||!items.length||items.length>50000)throw new Error('Ngân hàng câu hỏi cần có từ 1–50.000 câu');items.forEach(function(q){if(!q||typeof q.q!=='string'||!q.q.trim())throw new Error('Câu hỏi thiếu nội dung');q.type=q.type||'single';if(['single','multiple','boolean','text'].indexOf(q.type)<0)throw new Error('Trình duyệt hỗ trợ trắc nghiệm một/nhiều đáp án, đúng/sai và điền từ; câu hỏi tự luận vui lòng dùng ứng dụng Android');if(q.type==='text'){if(!Array.isArray(q.answers)||!q.answers.length)throw new Error('Câu hỏi điền từ thiếu answers');}else{if(!Array.isArray(q.a)||q.a.length<2)throw new Error('Câu hỏi thiếu các lựa chọn');var indices=q.type==='multiple'?q.correctIndices:[q.k];if(!Array.isArray(indices)||!indices.length||indices.some(function(i){return typeof i!=='number'||i%1||i<0||i>=q.a.length;}))throw new Error('Chỉ số đáp án đúng không hợp lệ');}});return items;}
 function importText(text){try{var value=JSON.parse(String(text).replace(/^\uFEFF/,''));bank=validate(Array.isArray(value)?value:value.items);save('bank',bank);round=null;levels();error('Đã nhập '+bank.length+' câu hỏi, hãy bắt đầu một lượt mới.');}catch(e){error(e.message);}}
 var bankImportVersion=0;
 function importFile(file){
  if(!file)return;
  var version=++bankImportVersion;
  if(file.size>4000000){error('Ngân hàng câu hỏi vượt quá 4 MB, vui lòng tách nhỏ');return;}
  var reader=new FileReader();
  reader.onload=function(){if(version===bankImportVersion)importText(reader.result);};
  reader.onerror=function(){if(version===bankImportVersion)error('Đọc tệp thất bại');};
  reader.readAsText(file);
 }
 $('importText').onclick=function(){bankImportVersion++;importText($('bankText').value);};
 $('bankFile').onchange=function(){importFile(this.files&&this.files[0]);};
 var bankFileDrop=$('bankFileDrop');
 if(bankFileDrop){
  bankFileDrop.ondragover=function(event){
   var transfer=event.dataTransfer;
   if(!transfer||Array.prototype.indexOf.call(transfer.types||[],'Files')<0)return;
   event.preventDefault();
   transfer.dropEffect='copy';
   this.setAttribute('data-file-drag','');
  };
  bankFileDrop.ondragleave=function(event){
   if(event.relatedTarget&&this.contains(event.relatedTarget))return;
   this.removeAttribute('data-file-drag');
  };
  bankFileDrop.ondrop=function(event){
   this.removeAttribute('data-file-drag');
   var files=event.dataTransfer&&event.dataTransfer.files;
   if(!files||!files.length)return;
   event.preventDefault();
   if(files.length>1){bankImportVersion++;error('Mỗi lần chỉ có thể kéo thả một tệp JSON');return;}
   importFile(files[0]);
  };
 }
 $('exportBank').onclick=function(){if(!window.Blob||!window.URL||!URL.createObjectURL){$('bankText').value=JSON.stringify({items:bank},null,2);error('Vui lòng sao chép JSON ngân hàng câu hỏi trong ô văn bản để lưu dự phòng.');return;}var blob=new Blob([JSON.stringify({items:bank},null,2)],{type:'application/json'});var url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download='studyontv-practice-bank.json';document.body.appendChild(a);a.click();document.body.removeChild(a);setTimeout(function(){URL.revokeObjectURL(url);},3000);};
 function shuffle(list){for(var i=list.length-1;i>0;i--){var j=Math.floor(Math.random()*(i+1)),tmp=list[i];list[i]=list[j];list[j]=tmp;}return list;}
 $('start').onclick=function(){var count=Number($('target').value);if(count%1||count<1||count>100){error('Mỗi lượt cần từ 1–100 câu');return;}var level=$('level').value,items=bank.filter(function(q){return q.enabled!==false&&(!level||q.level===level);});if(!items.length){error('Khối lớp đã chọn chưa có câu hỏi nào được bật');return;}round={items:shuffle(items.slice()),index:0,target:count,correct:0};error('');render();};
 function render(){feedback=false;selected=[];var q=round.items[round.index%round.items.length];$('stem').textContent=q.q;$('options').innerHTML='';$('feedback').textContent='';$('media').innerHTML='';$('written').value='';$('written').style.display=q.type==='text'?'block':'none';$('submit').style.display=q.type==='text'||q.type==='multiple'?'inline-block':'none';$('next').style.display='none';$('progress').textContent='Câu '+(round.index+1)+' / '+round.target;if(q.image&&/^(\/api\/media\/|\/assets\/img\/|https?:\/\/|data:image\/)/.test(q.image)){var img=document.createElement('img');img.src=q.image;img.alt='Hình minh họa câu hỏi';$('media').appendChild(img);}if(q.audio&&/^(\/api\/media\/|https?:\/\/)/.test(q.audio)){var audio=document.createElement('audio');audio.src=q.audio;audio.controls=true;$('media').appendChild(audio);}if(q.listen&&!q.audio){var lb=document.createElement('button');lb.textContent='▶ Nghe bài';lb.onclick=function(){if(!window.speechSynthesis||!window.SpeechSynthesisUtterance)return;var u=new SpeechSynthesisUtterance(String(q.listen));u.lang=q.language||'en-US';speechSynthesis.cancel();speechSynthesis.speak(u);};$('media').appendChild(lb);}if(q.type!=='text')q.a.forEach(function(option,index){var button=document.createElement('button');button.textContent=String.fromCharCode(65+index)+'. '+option;button.onclick=function(){if(feedback)return;if(q.type==='multiple'){var position=selected.indexOf(index);if(position<0)selected.push(index);else selected.splice(position,1);button.className=selected.indexOf(index)>=0?'selected':'';}else{selected=[index];answer();}};$('options').appendChild(button);});}
 function answer(){if(!round||feedback)return;var q=round.items[round.index%round.items.length],correct;if(q.type==='text'){var value=trim($('written').value).toLowerCase();if(!value){error('Vui lòng nhập đáp án trước');return;}correct=q.answers.some(function(a){return trim(a).toLowerCase()===value;});}else{if(!selected.length){error('Vui lòng chọn đáp án trước');return;}var expected=q.type==='multiple'?q.correctIndices:[q.k];correct=selected.length===expected.length&&expected.every(function(i){return selected.indexOf(i)>=0;});}feedback=true;if(window.SOTVSound)window.SOTVSound.playAnswer(!!correct,0,false);if(correct)round.correct++;var expectedText=q.type==='text'?q.answers.join(' / '):(q.type==='multiple'?q.correctIndices:[q.k]).map(function(i){return q.a[i];}).join(', ');$('feedback').textContent=(correct?'Đúng rồi!':'Cố gắng lần sau nhé. Đáp án đúng: '+expectedText)+(q.tip?'\nGiải thích: '+q.tip:'');$('next').style.display='inline-block';error('');}
 function nextQuestion(){if(!round||!feedback)return;round.index++;if(round.index>=round.target){var history=load('history',[]);history.unshift({at:Date.now(),total:round.target,correct:round.correct});save('history',history.slice(0,100));$('summary').textContent='Hoàn thành lượt này: đúng '+round.correct+' / '+round.target+' câu';$('next').style.display='none';round=null;}else render();}
 $('submit').onclick=answer;$('next').onclick=nextQuestion;
 $('written').onkeydown=function(e){e=e||window.event;var code=e.keyCode||e.which;if(code===13){if(e.preventDefault)e.preventDefault();if(!round)return;if(feedback)nextQuestion();else answer();}};
 $('read').onclick=function(){if(!round||!window.speechSynthesis){error('Trình duyệt này không hỗ trợ đọc thành tiếng');return;}var q=round.items[round.index%round.items.length],speech=new SpeechSynthesisUtterance(q.listen||q.q);speech.lang=q.language||(q.listen?'en-US':'vi-VN');speechSynthesis.cancel();speechSynthesis.speak(speech);};
 levels();var history=load('history',[]);if(history.length)$('summary').textContent='Lần luyện tập trước: đúng '+history[0].correct+' / '+history[0].total+' câu';
 if('serviceWorker' in navigator&&window.isSecureContext)navigator.serviceWorker.register('practice-sw.js').catch(function(){});
})();
