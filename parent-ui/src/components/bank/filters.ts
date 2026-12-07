/** Bộ lọc của trang Ngân hàng câu hỏi: tập trung tại một chỗ để tạo truy vấn phân trang, không lọc toàn bộ câu hỏi trên trình duyệt nữa */
export type Filter = {
 search:string;
 bank:string;
 type:string;
 star:string;
 subject:string;
 level:string;
 answerStatus:string;
 sort:string;
 showAll:boolean;
};

export const PAGE_SIZE=50;

export const defaultFilter:Filter={search:'',bank:'all',type:'all',star:'all',subject:'all',level:'all',answerStatus:'all',sort:'default',showAll:false};

export type FilterAction={type:'set';key:keyof Filter;value:string|boolean}|{type:'reset'};

export function filterReducer(state:Filter,action:FilterAction):Filter{
 if(action.type==='reset')return {...defaultFilter};
 return {...state,[action.key]:action.value};
}

/** Tạo chuỗi truy vấn cho /api/questions: lọc, tìm kiếm, sắp xếp và phân trang đều do SQL phía thiết bị xử lý */
export function buildQuery(filter:Filter,page:number,search:string){
 const params=new URLSearchParams({
  limit:String(PAGE_SIZE),
  offset:String(page*PAGE_SIZE),
  enabledOnly:filter.showAll?'false':'true',
  sort:filter.sort==='default'?'newest':filter.sort,
 });
 const keyword=search.trim();
 if(keyword)params.set('search',keyword);
 if(filter.bank!=='all')params.set('bank',filter.bank);
 if(filter.type!=='all')params.set('type',filter.type);
 if(filter.star!=='all')params.set('difficulty',filter.star);
 if(filter.subject!=='all')params.set('subject',filter.subject);
 if(filter.level!=='all')params.set('level',filter.level);
 if(filter.answerStatus==='wrong')params.set('wrong','1');
 if(filter.answerStatus==='mastered')params.set('answerStatus','mastered');
 return params.toString();
}

export function activeFilterCount(filter:Filter){
 return [filter.search,filter.bank,filter.type,filter.star,filter.subject,filter.level,filter.answerStatus]
  .filter(value=>value!==''&&value!=='all').length+(filter.showAll?1:0)+(filter.sort!=='default'?1:0);
}

export function extraFilterCount(filter:Filter){
 return [filter.subject,filter.level,filter.answerStatus].filter(value=>value!=='all').length+(filter.sort!=='default'?1:0);
}

export function hasFilters(filter:Filter){
 return !!filter.search||filter.bank!=='all'||filter.type!=='all'||filter.star!=='all'||filter.subject!=='all'||filter.level!=='all'||filter.answerStatus!=='all'||filter.showAll||filter.sort!=='default';
}
