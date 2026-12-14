<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import MaterialEditor from './MaterialEditor.vue'
import GapReport from './GapReport.vue'
import ProviderConfirmation from './ProviderConfirmation.vue'
import InterviewPage from './InterviewPage.vue'
import {clearInterviewHash} from './interviewRoute.js'
const props=defineProps({request:{type:Function,required:true},target:Object,initialInterview:Object,accountPane:String})
const emit=defineEmits(['resume','saved'])
const all=ref([]), versions=ref([]), chosenVersion=ref(''), active=ref(null), reports=ref([]), selectedReport=ref(null), materials=ref([])
const busy=ref(''), error=ref(''), note=ref(''), preview=ref(null), editing=ref(null), pane=ref('gap')
const confirmation=ref(null)
watch(pane,(now,previous)=>{confirmation.value=null;if(previous==='interview'&&now!=='interview')clearInterviewHash()})
const kindName=kind=>kind==='cover_letter'?'求职信':'定制简历要点'
const mode=item=>item.modelMode==='deepseek'?`DeepSeek · ${item.modelId}`:'测试替身（非真实 AI 输出）'
const utc=raw=>new Date(raw).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'})
const report=computed(()=>reports.value.find(r=>r.id===selectedReport.value))
const linkedWorkbench=computed(()=>all.value.find(x=>x.savedId===props.target?.id && x.resumeVersionId===chosenVersion.value))
const url=()=>`/api/workbenches/${active.value.id}`
const send=(path,method,data)=>props.request(path,{method,body:JSON.stringify(data)})
async function run(label,fn){
  if(busy.value)return
  busy.value=label;error.value='';note.value=''
  try{await fn()}catch(e){error.value=e.message}finally{busy.value=''}
}
async function load(){
  const [workbenches,history]=await Promise.all([props.request('/api/workbenches'),props.request('/api/resume')]);
  all.value=workbenches;versions.value=history.versions;chosenVersion.value=history.latestId??''
}
onMounted(()=>run('读取工作台',async()=>{
  await load()
  if(props.initialInterview){await loadDetail(props.initialInterview.workbenchId);pane.value='interview'}
}))
async function loadDetail(id){
  active.value=null;confirmation.value=null;reports.value=[];materials.value=[];preview.value=null;editing.value=null;pane.value=props.accountPane || 'gap'
  const path=`/api/workbenches/${id}`
  const [detail,savedReports,drafts]=await Promise.all([props.request(path),props.request(path+'/gap'),props.request(path+'/materials')]);
  active.value=detail;reports.value=savedReports;selectedReport.value=savedReports[0]?.id??null;materials.value=drafts
}
function open(id){run('读取工作台',()=>loadDetail(id))}
function create(){run('冻结岗位和简历',async()=>{
  const created=await send('/api/workbenches','POST',{savedId:props.target.id,resumeVersionId:Number(chosenVersion.value)})
  await load();await loadDetail(created.id);note.value='已创建独立的岗位/JD 与简历快照。'
})}
function removeWorkbench(){
  if(!active.value||!window.confirm('删除这个工作台及其 JD 快照、报告、求职材料、面试及其已采纳学习任务？原始岗位和主简历不会删除。'))return
  run('删除工作台',async()=>{await props.request(url(),{method:'DELETE'});clearInterviewHash();active.value=null;await load();note.value='已删除工作台。'})
}
function prepareProvider(kind=null){run('准备脱敏预览',async()=>{
  const inputs=await props.request(url()+'/disclosure')
  confirmation.value={kind,inputs}
})}
function acceptProvider(grant){
  const plan=confirmation.value
  if(!plan||busy.value)return
  confirmation.value=null
  if(plan.kind){
    run('DeepSeek 正在筛选原文',async()=>{preview.value=await send(url()+'/materials/preview','POST',{kind:plan.kind,...grant});editing.value=null})
    return
  }
  run('DeepSeek 正在分析',async()=>{
    const result=await send(url()+'/gap','POST',grant)
    reports.value.unshift(result);selectedReport.value=result.id
  })
}
function closePreview(){run('清理未确认的预览',async()=>{
  await props.request(url()+`/materials/preview/${preview.value.previewId}`,{method:'DELETE'})
  preview.value=null
})}
function confirm(text){run('保存材料',async()=>{
  const saved=await send(url()+'/materials','POST',{previewId:preview.value.previewId,text});
  materials.value=[saved,...materials.value.filter(x=>x.id!==saved.id)];preview.value=null;note.value='已另存为求职材料；主简历没有修改。'
})}
function update(text){run('保存编辑',async()=>{
  const id=editing.value.id, updated=await send(url()+`/materials/${id}`,'PUT',{text});
  materials.value=materials.value.map(x=>x.id===id?updated:x);editing.value=null;note.value='已保存用户编辑。'
})}
function remove(item){
  if(!window.confirm('只删除这份求职材料，不影响主简历、报告和其他稿件。确定删除吗？'))return
  run('删除材料',async()=>{await props.request(url()+`/materials/${item.id}`,{method:'DELETE'});materials.value=materials.value.filter(x=>x.id!==item.id);if(editing.value?.id===item.id)editing.value=null;note.value='已删除材料。'})
}
function copy(text){run('复制材料',async()=>{await navigator.clipboard.writeText(text);note.value='已复制。'})}
</script>

<template>
  <div v-if="!accountPane" class="page-title"><p class="eyebrow">岗位 / WORKBENCH</p><h1>岗位求职工作台</h1><p>选定版本、核对证据，再决定准备什么材料。</p></div>
  <p v-if="busy" class="notice" role="status">{{busy}}…</p>
  <p v-if="error" class="notice danger" role="alert">{{error}}</p>
  <p v-if="note" class="notice positive" role="status">{{note}}</p>
  <div v-if="!active" class="form-grid">
    <section class="panel form"><h2>历史工作台</h2><p v-if="!all.length">暂无工作台。先收藏一个岗位并准备简历。</p>
      <button v-for="entry in all" :key="entry.id" class="subtle wb-history" :disabled="!!busy" @click="open(entry.id)">{{entry.jobTitle}} · {{entry.company}} · 简历 #{{entry.resumeVersionId}}</button>
      <div class="actions"><button class="subtle" :disabled="!!busy" @click="emit('saved')">前往已存岗位</button><button class="subtle" :disabled="!!busy" @click="emit('resume')">管理主简历</button><button v-if="error" class="subtle" :disabled="!!busy" @click="run('读取工作台',load)">重新读取</button></div>
    </section>
    <form v-if="target" class="panel form" @submit.prevent="create">
      <h2>为此岗位建立工作台</h2><p>{{target.job.row.title}} · {{target.job.row.company}}</p>
      <label>选择简历版本<select v-model="chosenVersion" required :disabled="!!busy||!versions.length"><option disabled value="">尚无简历版本</option><option v-for="v in versions" :key="v.id" :value="v.id">版本 #{{v.id}} · {{utc(v.createdAt)}}</option></select></label>
      <p>工作台保留当时的岗位与补录。取消收藏并不会删除这份工作台；建立新上下文不会覆盖旧报告。</p>
      <button v-if="linkedWorkbench" class="primary" type="button" :disabled="!!busy" @click="open(linkedWorkbench.id)">打开该版本已有的工作台</button>
      <button :class="linkedWorkbench ? 'subtle' : 'primary'" :disabled="!!busy||!chosenVersion">{{linkedWorkbench ? '按当前 JD 建立新快照' : '建立工作台'}}</button>
    </form>
  </div>
  <template v-else>
    <section class="panel form wb-detail">
      <div class="job-head"><div><h2>{{active.jobSnapshot.job.row.title}}</h2><p>{{active.jobSnapshot.job.row.company}} · {{active.jobSnapshot.job.kind==='simulated'?'模拟岗位':'授权岗位'}} · {{active.jobSnapshot.job.sourceKey}} · {{active.jobSnapshot.job.snapshotOn}} 快照</p></div><span class="badge success">简历 #{{active.resume.id}}</span></div>
      <details><summary>核对原始输入快照</summary><div class="wb-grid">
        <div><h3>冻结 JD</h3><pre class="wb-text">{{active.jobSnapshot.job.row.responsibilities || '无原始职责'}}
{{active.jobSnapshot.job.row.requirements || '无原始要求'}}</pre><p v-if="active.jobSnapshot.userResponsibilities||active.jobSnapshot.userRequirements"><strong>用户补录</strong></p><pre v-if="active.jobSnapshot.userResponsibilities||active.jobSnapshot.userRequirements" class="wb-text">{{[active.jobSnapshot.userResponsibilities,active.jobSnapshot.userRequirements].filter(Boolean).join('\n')}}</pre></div>
        <div><h3>冻结简历</h3><pre class="wb-text">{{active.resume.text}}</pre></div>
      </div></details>
      <div class="actions"><button class="subtle" :disabled="!!busy" @click="clearInterviewHash();confirmation=null;pane='gap';active=null">返回工作台列表</button><button class="subtle" :disabled="!!busy" @click="removeWorkbench">删除工作台</button></div>
    </section>
    <div v-if="!accountPane" class="segment wb-tabs"><button :class="{chosen:pane==='gap'}" :disabled="!!busy" @click="pane='gap'">岗位对照</button><button :class="{chosen:pane==='material'}" :disabled="!!busy" @click="pane='material'">求职材料</button><button :class="{chosen:pane==='interview'}" :disabled="!!busy" @click="pane='interview'">模拟面试</button></div>
    <ProviderConfirmation v-if="confirmation" :confirmation="confirmation" :workbench="active" :busy="!!busy" @accept="acceptProvider" @cancel="confirmation=null"/>
    <template v-if="pane==='gap'">
      <section class="panel form"><h2>岗位对照报告</h2><p>对照冻结 JD 和简历。没找到证据不表示不会；历史报告不会被新分析覆盖。</p>
        <div class="actions"><button class="primary" :disabled="!!busy||!!confirmation" @click="prepareProvider()">用 DeepSeek 分析</button><label v-if="reports.length">历史报告<select v-model="selectedReport" :disabled="!!busy"><option v-for="r in reports" :key="r.id" :value="r.id">#{{r.id}} · {{utc(r.createdAt)}}</option></select></label></div>
      </section>
      <div v-if="report" class="wb-stack"><p class="eyebrow">报告 #{{report.id}} · {{mode(report)}} · 冻结简历 #{{active.resume.id}}</p><GapReport :report="report" :resume="active.resume"/></div>
      <p v-else class="notice">还没有报告。点击「用 DeepSeek 分析」，核对外发范围并同意后才会开始。</p>
    </template>
    <template v-else-if="pane==='material'">
      <section class="panel form"><h2>准备求职材料</h2><p>生成与保存是两步；材料不依赖已有差距报告，不会覆盖主简历或自动投递。</p>
        <div class="actions"><button class="primary" :disabled="!!busy||!!confirmation||!!preview||!!editing" @click="prepareProvider('resume_bullets')">生成定制简历要点</button><button class="subtle" :disabled="!!busy||!!confirmation||!!preview||!!editing" @click="prepareProvider('cover_letter')">生成求职信</button></div>
      </section>
      <p v-if="preview" class="notice">{{mode(preview)}}</p>
      <MaterialEditor v-if="preview" :key="preview.previewId" :item="preview" :busy="!!busy" @confirm="confirm" @close="closePreview"/>
      <MaterialEditor v-if="editing" :key="editing.id" :item="editing" :busy="!!busy" editing @confirm="update" @close="editing=null"/>
      <div class="wb-stack"><article v-for="item in materials" :key="item.id" class="panel form">
        <div class="job-head"><h3>{{kindName(item.kind)}} #{{item.id}}</h3><span class="badge success">{{item.userEdited?'用户编辑':'确认采用原稿'}}</span></div>
        <small>{{mode(item)}}</small><pre class="wb-text">{{item.text}}</pre>
        <div class="actions"><button class="subtle" :disabled="!!busy||!!preview||!!editing" @click="editing=item">编辑材料</button><button class="subtle" :disabled="!!busy" @click="copy(item.text)">复制材料</button><button class="subtle" :disabled="!!busy" @click="remove(item)">删除材料</button></div>
      </article></div>
    </template>
    <InterviewPage v-else :key="active.id" :request="request" :workbench="active" />
  </template>
</template>
