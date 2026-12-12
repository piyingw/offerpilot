<script setup>
import { onMounted, ref } from 'vue'
const props=defineProps({request:{type:Function,required:true}})
const history=ref({latestId:null,versions:[]}), viewed=ref(null), text=ref(''), busy=ref(false), error=ref(''), note=ref('')
const time=raw=>new Date(raw).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})
async function guarded(fn) {
  if(busy.value)return
  busy.value=true;error.value='';note.value=''
  try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}
}
async function load() {
  history.value=await props.request('/api/resume')
  viewed.value=history.value.latestId===null?null:await props.request(`/api/resume/versions/${history.value.latestId}`)
  text.value=viewed.value?.text||''
}
onMounted(()=>guarded(load))
function inspect(id) {guarded(async()=>{viewed.value=await props.request(`/api/resume/versions/${id}`)})}
function save(){guarded(async()=>{
  await props.request('/api/resume/versions',{method:'POST',body:JSON.stringify({text:text.value,baseVersionId:history.value.latestId})})
  await load();note.value='已另存为新的主简历版本。旧版本保留。'
})}
function clear(){
  if(!window.confirm('确定删除主简历及全部版本？仍被工作台引用时，系统会拒绝删除。'))return
  guarded(async()=>{await props.request('/api/resume',{method:'DELETE'});await load();note.value='已删除主简历。'})
}
</script>
<template>
  <div class="page-title"><p class="eyebrow">我的资料 / RESUME</p><h1>主简历</h1><p>以文本维护一份可追溯的主简历。保存新版本不会改变旧工作台。</p></div>
  <div v-if="error" class="notice danger" role="alert">{{error}} <button class="subtle" type="button" :disabled="busy" @click="guarded(load)">重新读取</button></div>
  <div v-if="note" class="notice positive" role="status">{{note}}</div>
  <div class="form-grid">
    <form class="panel form" @submit.prevent="save">
      <h2>{{history.latestId===null?'创建简历':'编辑最新简历'}}</h2>
      <p>建议先删除姓名、联系方式、详细地址及其他不想提交给模型的信息。保存简历只写本机，不调用 DeepSeek。</p>
      <label>简历正文<textarea v-model="text" maxlength="16000" required rows="12" :disabled="busy" placeholder="粘贴技能、项目与经历。首版支持文本，不解析 PDF。"></textarea></label>
      <div class="actions"><button class="primary" :disabled="busy||!text.trim()">保存新版本</button><button v-if="history.versions.length" class="subtle" type="button" :disabled="busy" @click="clear">删除主简历</button></div>
    </form>
    <section class="panel form"><h2>历史版本</h2><p v-if="!history.versions.length">暂无已保存的版本。</p>
      <button v-for="v in history.versions" :key="v.id" class="subtle" type="button" :aria-pressed="viewed?.id===v.id" :disabled="busy" @click="inspect(v.id)">版本 #{{v.id}} · {{time(v.createdAt)}}</button>
      <template v-if="viewed"><p><strong>版本 #{{viewed.id}} 原文（只读）</strong></p><pre class="wb-text">{{viewed.text}}</pre></template>
    </section>
  </div>
</template>
