<script setup>
import {computed,onBeforeUnmount,onMounted,ref} from 'vue'
const props=defineProps({request:Function,workbench:Object,session:Object,accountMode:Boolean})
const progress=ref(null), error=ref(''), busy=ref(false), loaded=ref(false), preview=ref(null), rights=ref(false), picks=ref({})
const dimensions=[['technical','技术正确性'],['expression','表达结构'],['coverage','岗位覆盖']]
const statuses={queued:'复盘已排队',running:'正在复盘',recoverable:'复盘可恢复',awaiting_confirmation:'等待人工确认',completed:'复盘已完成'}
const allowed=computed(()=>props.session.turns.some(t=>t.disposition==='answered'))
const protectedJob=computed(()=>props.workbench.jobSnapshot.job.kind==='authorized')
const branches=computed(()=>progress.value?.progress?.report?.branches||{})
const suggestions=computed(()=>progress.value?.progress?.report?.suggestions||[])
const ready=computed(()=>progress.value?.state==='awaiting_confirmation')
const label=computed(()=>progress.value?.decisionPending&&['queued','running'].includes(progress.value?.state)?'正在写入确认结果':statuses[progress.value?.state])
let timer, closed=false
const path=()=>props.accountMode?`/api/interviews/${props.session.id}/review`:`/api/workbenches/${props.workbench.id}/interviews/${props.session.id}/review`
function set(value){
  if(closed)return
  if(value?.state==='awaiting_confirmation'&&progress.value?.state!=='awaiting_confirmation'){
    picks.value=Object.fromEntries((value.progress?.report?.suggestions||[]).map(t=>[t.id,{enabled:false,title:t.title}]))
  }
  progress.value=value;loaded.value=true
}
function schedule(){
  clearTimeout(timer)
  if(!closed&&['queued','running'].includes(progress.value?.state))timer=setTimeout(read,1100)
}
async function read(){
  if(closed||busy.value)return
  try{set(await props.request(path()));error.value=''}catch(e){if(!closed)error.value=e.message}finally{schedule()}
}
onMounted(read)
onBeforeUnmount(()=>{closed=true;clearTimeout(timer)})
async function run(fn){
  if(busy.value)return
  clearTimeout(timer); busy.value=true;error.value=''
  try{await fn()}catch(e){if(!closed)error.value=e.message}finally{busy.value=false;schedule()}
}
function post(suffix,body){return props.request(path()+suffix,{method:'POST',body:JSON.stringify(body)})}
function start(mode){run(async()=>{
  set(await post('',{mode,allowProvider:mode==='deepseek',allowJobDisclosure:mode==='deepseek'&&rights.value}));preview.value=null
})}
function prepare(){run(async()=>{rights.value=false;preview.value=await props.request(path()+'/disclosure')})}
function retry(){run(async()=>set(await post('/retry',{expectedRevision:progress.value.revision})))}
function submit(skip=false){
  const selected=skip?{}:Object.fromEntries(Object.entries(picks.value).filter(([,v])=>v.enabled).map(([k,v])=>[k,v.title.trim()]))
  if(!skip&&(!Object.keys(selected).length||Object.values(selected).some(x=>!x))){error.value='请勾选并填写任务，或选择全部跳过。';return}
  run(async()=>set(await post('/decision',{expectedRevision:progress.value.revision,selected})))
}
function cite(number){
  const target=document.getElementById(`interview-answer-${props.session.id}-${number}`)
  if(target){target.focus();target.scrollIntoView({block:'nearest'})}
}
</script>

<template>
  <section class="panel form interview-review" aria-label="面试复盘">
    <div class="job-head"><div><p class="eyebrow">复盘 / INTERVIEW REVIEW</p><h2>面试复盘</h2></div><span v-if="progress" class="gap-status" role="status">{{label}}</span></div>
    <div v-if="error" class="notice danger" role="alert">{{error}} <button type="button" class="subtle" :disabled="busy" @click="read">重新读取复盘</button></div>
    <p v-if="!allowed">本场没有已提交的回答，无法生成复盘。</p>
    <p v-else-if="!loaded&&!error" role="status">正在读取复盘…</p>
    <template v-else-if="!progress&&loaded&&allowed">
      <p>冻结已提交的回答。三路分别评估，建议需你确认才会进入学习任务。</p>
      <div v-if="!preview" class="actions"><button class="primary" :disabled="busy" @click="start('practice')">开始离线复盘</button><button class="subtle" :disabled="busy" @click="prepare">用 DeepSeek 复盘</button></div>
      <div v-if="preview" class="interview-disclosure">
        <h3>确认复盘资料外发</h3><p>仅使用以下脱敏答复和冻结 JD，不发送简历。技术和表达分支只读答复；覆盖分支额外读取 JD。模型调用可能收费。请检查剩余隐私。</p>
        <details open><summary>查看脱敏问答 · {{preview.answers.length}} 条</summary><div v-for="a in preview.answers" :key="a.number"><strong>第 {{a.number}} 题：{{a.question}}</strong><pre class="wb-text">{{a.answer}}</pre></div></details>
        <details><summary>查看冻结 JD · {{preview.jd.length}} 段</summary><pre v-for="j in preview.jd" :key="j.id" class="wb-text">{{j.text}}</pre></details>
        <label v-if="protectedJob" class="check"><input v-model="rights" type="checkbox">我确认岗位来源允许向 DeepSeek 提交这份 JD。</label>
        <div class="actions"><button class="primary" :disabled="busy||(protectedJob&&!rights)" @click="start('deepseek')">同意并提交复盘</button><button class="subtle" :disabled="busy" @click="preview=null">取消，不发送</button></div>
      </div>
    </template>
    <template v-if="progress">
      <p>{{progress.mode==='practice'?'离线固定规则提示：不是 AI 评分。':'获准的 DeepSeek 复盘；下方会标注实际输出来源。'}}</p>
      <div class="review-grid">
        <article v-for="[id,title] in dimensions" :key="id" class="review-branch" :aria-label="title">
          <strong>{{title}}</strong><p class="badge" :class="progress.progress?.done?.includes(id)?'success':'warning'">{{progress.progress?.done?.includes(id)?'结果已保留':progress.state==='recoverable'?'未完成 · 可恢复':['running','queued'].includes(progress.state)?'执行中 / 等待':'无结果'}}</p>
          <template v-if="branches[id]"><p>{{branches[id].summary}}</p><small v-if="branches[id].modelMode==='fixture'">测试替身 · 非真实模型</small>
            <p v-if="!branches[id].evidence.length">本轮无可引用答复，不据此推断用户不会。</p>
            <div v-for="(e,i) in branches[id].evidence" :key="i" class="review-evidence"><button class="subtle" @click="cite(e.number)">定位第 {{e.number}} 题</button><p class="wb-text">{{e.quote}}</p><p>{{e.comment}}</p></div>
          </template>
        </article>
      </div>
      <div v-if="progress.state==='recoverable'" class="notice warning"><p>{{progress.error}}</p><button class="primary" :disabled="busy" @click="retry">从原检查点继续</button></div>
      <section v-if="ready" class="review-confirm" aria-label="确认学习建议">
        <h3>确认学习建议</h3><p>勾选要采纳的任务，或改好名称再确认。未选中的不会保存。</p>
        <template v-for="item in suggestions" :key="item.id">
          <label class="check"><input v-model="picks[item.id].enabled" type="checkbox" :disabled="busy">采纳：{{item.title}}</label>
          <label v-if="picks[item.id].enabled">任务名称<textarea v-model="picks[item.id].title" rows="2" maxlength="180" :disabled="busy"></textarea></label>
        </template>
        <p v-if="!suggestions.length">没有证据充分的草稿，可以零新增结束复盘。</p>
        <div class="actions"><button class="primary" :disabled="busy||!Object.values(picks).some(x=>x.enabled)" @click="submit()">确认并写入选中任务</button><button class="subtle" :disabled="busy" @click="submit(true)">全部跳过</button></div>
      </section>
      <section v-if="progress.state==='completed'" class="review-confirm" aria-label="已入库学习任务">
        <h3>已入库学习任务</h3><p v-if="!progress.tasks.length">本次未新增学习任务。</p>
        <ul v-else><li v-for="t in progress.tasks" :key="t.id"><strong>{{t.title}}</strong> <button class="subtle" @click="cite(t.turn)">查看第 {{t.turn}} 题证据</button></li></ul>
      </section>
    </template>
  </section>
</template>
