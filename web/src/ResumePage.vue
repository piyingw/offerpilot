<script setup>
import { computed, onMounted, ref } from 'vue'
import ResumePaper from './ResumePaper.vue'
import ResumeVisualEditor from './ResumeVisualEditor.vue'
import { readResumeFile, resumeLimit, resumeSize, resumeTemplates } from './resumeMarkdown.js'
const props=defineProps({request:{type:Function,required:true},accountMode:Boolean})
const history=ref({latestId:null,versions:[]}), viewed=ref(null), text=ref(''), savedText=ref(''), busy=ref(false), error=ref(''), note=ref(''), fileName=ref(''), styleId=ref('campus'), loaded=ref(false)
const inlineEditing=ref(false), advanced=ref(false)
const format=computed(()=>resumeTemplates.find(t=>t.id===styleId.value))
const dirty=computed(()=>text.value!==savedText.value)
const count=computed(()=>resumeSize(text.value))
const canSave=computed(()=>loaded.value&&!busy.value&&!inlineEditing.value&&dirty.value&&text.value.trim()&&count.value<=resumeLimit)
const time=raw=>new Date(raw).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})
async function guarded(fn) {
  if(busy.value)return
  busy.value=true;error.value='';note.value=''
  try{await fn()}catch(e){error.value=e.message}finally{busy.value=false}
}
async function load() {
  const list=await props.request('/api/resume')
  const latest=list.latestId===null?null:await props.request(`/api/resume/versions/${list.latestId}`)
  history.value=list;viewed.value=null;savedText.value=latest?.text||'';text.value=savedText.value;fileName.value='';loaded.value=true
}
onMounted(()=>guarded(load))
function inspect(id) {if(inlineEditing.value)return;guarded(async()=>{viewed.value=await props.request(`/api/resume/versions/${id}`)})}
function reload(){if(!dirty.value||window.confirm('重新读取会替换未保存草稿。确定继续？'))guarded(load)}
function save(){if(canSave.value)guarded(async()=>{
  const result=await props.request('/api/resume/versions',{method:'POST',body:JSON.stringify({text:text.value,baseVersionId:history.value.latestId})})
  history.value={latestId:result.id,versions:[{id:result.id,createdAt:result.createdAt},...history.value.versions]}
  savedText.value=result.text;text.value=result.text;viewed.value=null;fileName.value='';note.value='已保存新版本。原版本和已有岗位对照未改变。'
})}
function clear(){
  if(!window.confirm('确定删除主简历及全部版本？仍被工作台引用时，系统会拒绝删除。'))return
  guarded(async()=>{await props.request('/api/resume',{method:'DELETE'});await load();note.value='已删除主简历。'})
}
function useTemplate(){
  if(busy.value||inlineEditing.value||!loaded.value)return
  if(dirty.value&&!window.confirm('用模板新建会替换当前未保存草稿。确定继续？'))return
  text.value=format.value.body;fileName.value='';viewed.value=null;error.value='';note.value='已载入模板草稿。填写后再保存为新版本。'
}
function downloadTemplate(){
  const file=URL.createObjectURL(new Blob([format.value.body],{type:'text/markdown;charset=utf-8'}))
  const link=document.createElement('a');link.href=file;link.download=`职迹-${format.value.name}.md`;link.click()
  setTimeout(()=>URL.revokeObjectURL(file),1000)
}
function openFile(event){
  const control=event.target;const file=control.files?.[0];control.value=''
  if(!file||busy.value||inlineEditing.value||!loaded.value)return
  if(dirty.value&&!window.confirm('导入会替换当前未保存草稿。确定继续？'))return
  guarded(async()=>{text.value=await readResumeFile(file);fileName.value=file.name;viewed.value=null;note.value='已导入草稿。可以点击简历里的文字修改，保存后才创建版本。'})
}
</script>
<template>
  <div class="page-title"><p class="eyebrow">我的资料 / RESUME</p><h1>简历中心</h1><p>在右侧简历上直接改文字，不需要懂 Markdown。导入或从模板开始，改完再保存版本。</p></div>
  <div v-if="error" class="notice danger" role="alert">{{error}} <button class="subtle" type="button" :disabled="busy||inlineEditing" @click="reload">重新读取</button></div>
  <div v-if="note" class="notice positive" role="status">{{note}}</div>
  <div class="actions resume-tools"><label class="resume-file">导入 Markdown<input type="file" accept=".md,.markdown,text/markdown" :disabled="busy||inlineEditing||!loaded" @change="openFile"></label><small>UTF-8 · 不超过 16,000 字符 · 导入与预览不调用 DeepSeek</small><a v-if="!accountMode" href="/m2/resume-demo.md" download>下载合成简历样例</a></div>
  <section class="resume-templates" aria-label="三套简历排版">
    <button v-for="t in resumeTemplates" :key="t.id" type="button" class="subtle resume-template" :aria-pressed="styleId===t.id" @click="styleId=t.id"><span class="resume-mini" :data-template="t.id" aria-hidden="true"></span><strong>{{t.name}}</strong><small>{{t.summary}}</small></button>
  </section>
  <div class="resume-cols resume-visual-layout">
    <aside class="panel form resume-actions-panel">
      <div><h2>当前草稿</h2><small>{{dirty?'未保存草稿':history.latestId?'简历 #'+history.latestId:'新简历'}}<span v-if="fileName"> · {{fileName}}</span></small></div>
      <p class="resume-help">点击简历里的姓名、标题或经历，直接修改。先点「应用修改」，再保存为新版本。</p>
      <small :class="{'resume-over':count>resumeLimit}">{{count}} / {{resumeLimit.toLocaleString('zh-CN')}} 字符</small>
      <div class="actions"><button class="primary" type="button" :disabled="!canSave" @click="save">保存新版本</button><button class="subtle" type="button" @click="downloadTemplate">下载 .md 模板</button></div>
      <button v-if="text.trim()||viewed" class="subtle" type="button" :disabled="busy||inlineEditing||!loaded" @click="useTemplate">用选中模板新建</button>
      <details class="resume-advanced" :open="advanced" @toggle="advanced=$event.target.open">
        <summary>高级编辑 · Markdown 源文</summary>
        <label>简历正文<textarea v-model="text" rows="12" spellcheck="false" :disabled="busy||inlineEditing||!loaded" placeholder="可以编辑原始 Markdown，也可回到右侧直接改字。" @input="viewed=null"></textarea></label>
      </details>
      <p v-if="inlineEditing" class="resume-help" role="status">正在修改一个段落。请先应用或取消这次修改。</p>
    </aside>
    <section class="panel form" aria-label="简历预览与编辑">
      <div class="job-head"><div><h2>{{viewed?'历史简历 #'+viewed.id:'可编辑简历'}} · {{format.name}}</h2><small>{{viewed?'只读历史 · 不会覆盖当前草稿':'点正文即可编辑；列表可以添加或删除条目'}}</small></div><button v-if="viewed" class="subtle" @click="viewed=null">返回草稿</button></div>
      <ResumePaper v-if="viewed" :text="viewed.text" :style-id="styleId"/>
      <ResumeVisualEditor v-else :text="text" :style-id="styleId" :disabled="busy||!loaded" @update:text="text=$event;note='';error=''" @editing="inlineEditing=$event" @starter="useTemplate"/>
    </section>
  </div>
  <section class="panel form wb-stack resume-history"><div class="job-head"><div><h2>历史版本</h2><p class="resume-help">已有工作台继续使用当时绑定的版本。</p></div><button v-if="history.versions.length" class="subtle" type="button" :disabled="busy||inlineEditing" @click="clear">删除主简历</button></div>
    <p v-if="!history.versions.length" class="resume-help">暂无已保存的版本。</p>
    <div v-else class="actions"><button v-for="v in history.versions" :key="v.id" class="subtle" type="button" :aria-pressed="viewed?.id===v.id" :disabled="busy||inlineEditing" @click="inspect(v.id)">版本 #{{v.id}} · {{time(v.createdAt)}}</button></div>
  </section>
</template>
