<script setup>
import {computed,onBeforeUnmount,onMounted,ref,watch} from 'vue'
import ProviderConfirmation from './ProviderConfirmation.vue'
import InterviewReview from './InterviewReview.vue'
import {clearInterviewHash,interviewHash,interviewFromHash} from './interviewRoute.js'

const props=defineProps({request:Function,workbench:Object,accountSession:Object})
const emit=defineEmits(['back'])
const sessions=ref([]), focusOptions=ref([]), focusKey=ref(''), session=ref(null), busy=ref(''), error=ref(''), note=ref('')
const provider=ref(null), answerPreview=ref(null), draft=ref('')
let mounted=true, command=null
onBeforeUnmount(()=>{mounted=false})
const base=()=>props.accountSession?'/api/interviews':`/api/workbenches/${props.workbench.id}/interviews`
const url=()=>`${base()}/${session.value.id}`
const post=(path,data)=>props.request(path,{method:'POST',body:JSON.stringify(data)})
const focusOf=item=>`${item.reviewId}/${item.suggestionId}`
const chosenFocus=computed(()=>focusOptions.value.find(item=>focusOf(item)===focusKey.value))
const toolLabel={get_jd_requirement:'读取岗位要求',get_resume_evidence:'读取简历证据',get_answer_excerpt:'读取回答片段'}
const status={needs_question:'等待出题',awaiting_answer:'等待回答',finished:'已结束'}
const mode=value=>value==='deepseek'?'DeepSeek 面试':'固定题练习'
const current=computed(()=>session.value?.state==='awaiting_answer'?session.value.turns.at(-1):null)
const past=computed(()=>session.value?.turns.filter(t=>t.disposition!=='pending')??[])
watch(draft,()=>{answerPreview.value=null;command=null})
async function run(label,fn){
  if(busy.value)return
  busy.value=label;error.value='';note.value=''
  try{await fn()}catch(e){if(mounted)error.value=e.message}finally{busy.value=''}
}
async function load(){
  const [existing,options]=await Promise.all([props.request(base()),props.request(base()+'/focus')]);sessions.value=existing;focusOptions.value=options
}
function select(data){
  if(!mounted)return
  session.value=data
  if(props.accountSession)return
  const hash=interviewHash(props.workbench.id,data.id)
  if(hash)history.replaceState(null,'',hash)
}
async function open(id){const result=await props.request(`${base()}/${id}`);select(result);if(props.accountSession)draft.value=result.draft||''}
onMounted(()=>run('读取面试记录',async()=>{
  if(props.accountSession){select(props.accountSession);draft.value=props.accountSession.draft||'';return}
  const pointer=interviewFromHash(window.location.hash)
  await load();if(pointer?.workbenchId===props.workbench.id)await open(pointer.sessionId)
}))
function create(selected,grants={}){run('创建面试',async()=>{
  const selectedFocus=selected==='deepseek'?provider.value?.focus:chosenFocus.value;
  const focus=selectedFocus?{reviewId:selectedFocus.reviewId,suggestionId:selectedFocus.suggestionId}:null;
  const data=await post(base(),{mode:selected,focus,...grants})
  if(!mounted)return
  provider.value=null;select(data);await load()
})}
function prepare(){run('核对本场输入',async()=>{
  provider.value={title:'创建 DeepSeek 面试',actionLabel:'允许此场出题并创建',focus:chosenFocus.value,inputs:await props.request(`/api/workbenches/${props.workbench.id}/disclosure`)}
})}
function next(){run('生成下一题',async()=>select(await post(url()+'/next',{expectedRevision:session.value.revision})))}
function reload(){run('刷新面试进度',async()=>{if(session.value)await open(session.value.id);else await load()})}
function checkAnswer(){run('准备回答脱敏预览',async()=>{
  const source=draft.value, number=current.value.number, revision=session.value.revision
  const preview=await post(url()+'/answer-disclosure',{expectedRevision:revision,number,answer:source})
  if(draft.value===source)answerPreview.value={text:preview.text,source,number,revision}
})}
function answer(skip=false,approved=false){
  if(!current.value||(!skip&&!draft.value.trim())||busy.value)return
  if(!skip&&session.value.mode==='deepseek'&&(!approved||answerPreview.value?.source!==draft.value||answerPreview.value?.revision!==session.value.revision))return
  const round=current.value.number, text=skip?'':draft.value
  const prior=command
  const key=prior&&prior.round===round&&prior.text===text&&prior.skip===skip?prior.key:crypto.randomUUID()
  command={round,text,skip,key}
  run(skip?'跳过本题':'保存回答',async()=>{
    const result=await post(url()+'/answers',{number:round,expectedRevision:session.value.revision,requestKey:key,skip,answer:text,allowAnswerDisclosure:approved})
    select(result);draft.value='';answerPreview.value=null;command=null
    note.value=skip?'已跳过；不会把未答内容当成证据。':'回答已保存。'
  })
}
function finish(){
  if(!window.confirm('结束本场面试并保留已提交的记录？结束后不能改写本场回答。'))return
  run('结束面试',async()=>{select(await post(url()+'/finish',{expectedRevision:session.value.revision}));draft.value='';answerPreview.value=null})
}
function back(){
  if(props.accountSession){emit('back');return}
  session.value=null;focusKey.value='';provider.value=null;answerPreview.value=null;draft.value='';command=null;clearInterviewHash();reload()
}
function choose(id){run('打开面试',()=>open(id))}
function saveDraft(){run('保存本题草稿',async()=>{
  const result=await props.request(url()+'/draft',{method:'PUT',body:JSON.stringify({expectedRevision:session.value.revision,number:current.value.number,answer:draft.value})});select(result);emit('back')
})}
</script>

<template>
  <div class="wb-stack interview" aria-label="文字模拟面试">
    <p v-if="busy" class="notice" role="status">{{busy}}…</p>
    <div v-if="error" class="notice danger" role="alert">{{error}} <button type="button" class="subtle" :disabled="!!busy" @click="reload">重新读取进度</button></div>
    <p v-if="note" class="notice positive" role="status">{{note}}</p>
    <template v-if="!session">
      <section class="panel form">
        <h2>模拟面试</h2>
        <p>每次一问。提交的回答会保存在本场面试，刷新后可以接着答；未提交的草稿不保存。</p>
        <p>固定题是通用 Java 后端练习，不会发资料；DeepSeek 模式会按当前冻结岗位和简历出题，逐次预览回答外发范围。</p>
        <label v-if="focusOptions.length">本场复练重点<select v-model="focusKey" :disabled="!!busy||!!provider"><option value="">自由练习（不使用历史）</option><option v-for="focus in focusOptions" :key="focusOf(focus)" :value="focusOf(focus)">{{focus.title}} · 来自面试 #{{focus.sourceSessionId}}</option></select></label>
      <div class="actions"><button class="primary" type="button" :disabled="!!busy||!!provider" @click="create('practice')">开始固定题练习</button><button class="subtle" type="button" :disabled="!!busy||!!provider" @click="prepare">开始 DeepSeek 面试</button></div>
      </section>
      <ProviderConfirmation v-if="provider" :confirmation="provider" :workbench="workbench" :busy="!!busy" @accept="grant=>create('deepseek',grant)" @cancel="provider=null" />
      <section class="panel form"><h3>历史面试</h3>
        <p v-if="!sessions.length">暂无面试记录。</p>
        <button v-for="entry in sessions" :key="entry.id" class="subtle wb-history" type="button" :disabled="!!busy" @click="choose(entry.id)">面试 #{{entry.id}} · {{mode(entry.mode)}} · {{status[entry.state]}}</button>
      </section>
    </template>
    <template v-else>
      <section class="panel form">
        <div class="job-head"><div><p class="eyebrow">{{mode(session.mode)}} · #{{session.id}}</p><h2>{{status[session.state]}}</h2></div><span class="badge success">简历 #{{workbench.resume.id}}</span></div>
        <div class="actions"><button class="subtle" type="button" :disabled="!!busy" @click="back">返回面试列表</button><button v-if="session.state!=='finished'" class="subtle" type="button" :disabled="!!busy" @click="finish">结束本场面试</button></div>
        <p v-if="session.focus">复练重点：{{session.focus.title}} · 来自面试 #{{session.focus.sourceSessionId}}</p>
      </section>
      <section v-if="session.state==='needs_question'" class="panel form">
        <p v-if="session.turns.length">上一题已记录。出题失败时，刷新或点击下方按钮可重试，不必重新提交回答。</p>
        <p v-else>准备好后再出第一题。{{session.mode==='deepseek'?'出题将调用 DeepSeek。':'固定题不调用模型。'}}</p>
        <button class="primary" type="button" :disabled="!!busy" @click="next">{{session.turns.length?'生成下一题':'生成第一题'}}</button>
      </section>
      <section v-if="current" class="panel form interview-current" aria-label="当前问题">
        <p class="eyebrow">第 {{current.number}} 题 · {{current.kind==='follow_up'?'追问':'主问题'}} · {{current.modelMode==='fixture'?'测试替身':current.modelMode==='deepseek'?'DeepSeek':'固定题'}}</p>
        <h3>{{current.question}}</h3><small v-if="current.toolUsed">本题取证：{{toolLabel[current.toolUsed]}}</small>
        <label>我的回答<textarea v-model="draft" rows="5" maxlength="3000" :disabled="!!busy" placeholder="写下你会在面试中说的话…"></textarea></label>
        <div class="actions">
          <button v-if="accountSession" class="subtle" :disabled="!!busy" @click="saveDraft">保存草稿并退出</button>
          <button v-if="session.mode==='practice'" class="primary" type="button" :disabled="!!busy||!draft.trim()" @click="answer()">保存回答</button>
          <button v-else class="primary" type="button" :disabled="!!busy||!draft.trim()" @click="checkAnswer">查看脱敏回答</button>
          <button class="subtle" type="button" :disabled="!!busy" @click="answer(true)">跳过本题</button>
        </div>
        <section v-if="answerPreview" class="interview-disclosure" aria-label="回答外发范围">
          <h4>回答外发范围</h4><pre class="wb-text">{{answerPreview.text}}</pre>
          <p>只遮盖常见邮箱、手机号和证件号。现在仅保存原回答到本机；生成后续问题时，同意将这段脱敏文本发给 DeepSeek。</p>
          <div class="actions"><button class="primary" type="button" :disabled="!!busy" @click="answer(false,true)">同意并保存回答</button><button class="subtle" type="button" :disabled="!!busy" @click="answerPreview=null">返回修改</button></div>
        </section>
      </section>
      <section v-if="past.length" class="panel form" aria-label="已保存问答">
        <h3>已保存的问答</h3>
        <article v-for="turn in past" :id="`interview-answer-${session.id}-${turn.number}`" :key="turn.number" tabindex="-1" class="interview-turn">
          <small>第 {{turn.number}} 题 · {{turn.kind==='follow_up'?'追问':'主问题'}}</small><h4>{{turn.question}}</h4>
          <pre v-if="turn.disposition==='answered'" class="wb-text">{{turn.answer}}</pre><p v-else>{{turn.disposition==='skipped'?'已跳过':'结束时未回答'}}</p>
        </article>
      </section>
      <InterviewReview v-if="session.state==='finished'" :key="session.id" :request="request" :workbench="workbench" :session="session" :account-mode="!!accountSession" />
    </template>
  </div>
</template>
