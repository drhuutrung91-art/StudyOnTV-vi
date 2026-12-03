export type Provider={id:string,name:string,baseUrl:string,model:string,visionModel:string,note:string,keyUrl:string};

// Must stay in sync with GradingService.providers() in the Android app; custom goes last.
export const builtinProviders:Provider[]=[
 {id:'deepseek',name:'DeepSeek',baseUrl:'https://api.deepseek.com/v1',model:'deepseek-flash',visionModel:'deepseek-flash',note:'Giá hợp lý, hỗ trợ văn bản và ảnh viết tay (bật "Hỗ trợ nhận diện ảnh")',keyUrl:'https://platform.deepseek.com/api_keys'},
 {id:'gemini',name:'Google Gemini',baseUrl:'https://generativelanguage.googleapis.com/v1beta/openai',model:'gemini-2.5-flash',visionModel:'gemini-2.5-flash',note:'Hỗ trợ OpenAI-compatible & ảnh viết tay',keyUrl:'https://aistudio.google.com/apikey'},
 {id:'dashscope',name:'Alibaba Cloud Bailian (Qwen)',baseUrl:'https://dashscope.aliyuncs.com/compatible-mode/v1',model:'qwen3.8-flash',visionModel:'qwen3.8-flash',note:'',keyUrl:'https://bailian.console.aliyun.com/?apiKey=1'},
 {id:'zhipu',name:'Zhipu GLM',baseUrl:'https://open.bigmodel.cn/api/paas/v4',model:'glm-4.7-flash',visionModel:'glm-4.6v-flash',note:'Có mô hình miễn phí',keyUrl:'https://open.bigmodel.cn/usercenter/apikeys'},
 {id:'moonshot',name:'Moonshot Kimi',baseUrl:'https://api.moonshot.cn/v1',model:'kimi-k3.1-pro',visionModel:'kimi-k3.1-pro',note:'',keyUrl:'https://platform.moonshot.cn/console/api-keys'},
 {id:'siliconflow',name:'SiliconFlow',baseUrl:'https://api.siliconflow.cn/v1',model:'Qwen/Qwen3-8B',visionModel:'Qwen/Qwen3-VL-8B-Instruct',note:'',keyUrl:'https://cloud.siliconflow.cn/account/ak'},
 {id:'volcengine',name:'Volcengine Ark (Doubao)',baseUrl:'https://ark.cn-beijing.volces.com/api/v3',model:'doubao-seed-2-1-lite-260915',visionModel:'doubao-seed-2-1-lite-260915',note:'Điền Model ID vào tên mô hình (ví dụ: doubao-seed-2-1-lite-260915); cũng hỗ trợ Endpoint ID',keyUrl:'https://console.volcengine.com/ark'},
 {id:'openrouter',name:'OpenRouter',baseUrl:'https://openrouter.ai/api/v1',model:'openai/gpt-6-luna',visionModel:'openai/gpt-6-luna',note:'',keyUrl:'https://openrouter.ai/keys'},
 {id:'openai',name:'OpenAI',baseUrl:'https://api.openai.com/v1',model:'gpt-6-luna',visionModel:'gpt-6-luna',note:'',keyUrl:'https://platform.openai.com/api-keys'},
 {id:'ollama',name:'Ollama / LM Studio cục bộ',baseUrl:'http://192.168.1.10:11434/v1',model:'qwen3:8b',visionModel:'qwen3-vl:8b',note:'Máy tính trong mạng LAN, đổi địa chỉ thành IP máy đó; không cần API Key',keyUrl:''},
 {id:'custom',name:'Tùy chỉnh (tương thích OpenAI)',baseUrl:'',model:'',visionModel:'',note:'',keyUrl:''},
];
