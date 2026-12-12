<script setup>
import { computed, nextTick, ref } from 'vue'
const props=defineProps({item:{type:Object,required:true},resume:{type:Object,required:true}})
const grades={required:'必需',preferred:'加分',unspecified:'未标明'}
const labels={supported:'有证据',partial:'证据不足',not_found:'未找到证据',pending:'待核对'}
const sources={responsibilities:'原始职责',requirements:'原始任职要求',user_responsibilities:'用户补充职责',user_requirements:'用户补充要求'}
const location=ref(null), locationBox=ref(null)
const lines=computed(()=>props.resume.text.split(/\r\n|[\n\v\f\r\u0085\u2028\u2029]/u))
const hasLocation=e=>Number.isInteger(e.lineStart)&&Number.isInteger(e.lineEnd)&&e.lineStart>=1&&e.lineEnd>=e.lineStart&&e.lineEnd<=lines.value.length
const context=computed(()=>{
  if(!location.value)return []
  const {lineStart:start,lineEnd:end}=location.value
  const low=Math.max(1,start-2),high=Math.min(lines.value.length,end+2)
  return lines.value.slice(low-1,high).map((text,i)=>({number:i+low,text,highlight:i+low>=start&&i+low<=end}))
})
async function locate(e){
  if(location.value?.id===e.id){location.value=null;return}
  location.value=e;await nextTick();locationBox.value?.scrollIntoView({block:'nearest'})
}
</script>
<template>
  <article class="panel form gap-evidence">
    <div class="job-head"><div><p class="eyebrow">逐条证据 / EVIDENCE</p><h3>{{item.requirement}}</h3></div><span class="gap-status" :data-status="item.status">{{labels[item.status]}}</span></div>
    <div class="gap-columns">
      <section class="gap-quote"><h4>岗位要求什么</h4><small>{{sources[item.jdEvidence.source]||'JD 原文'}} · {{grades[item.importance]}}</small><blockquote>{{item.jdEvidence.text}}</blockquote></section>
      <section class="gap-quote"><h4>简历写了什么</h4><small>冻结简历 #{{resume.id}}</small>
        <template v-if="item.resumeEvidence.length">
          <div v-for="e in item.resumeEvidence" :key="e.id" class="gap-resume-quote"><strong v-if="e.section">{{e.section}}</strong><blockquote>{{e.text}}</blockquote>
            <button v-if="hasLocation(e)" class="subtle gap-locate" type="button" :aria-expanded="location?.id===e.id" @click="locate(e)">{{location?.id===e.id?'收起原文':'定位简历原文'}} · 第 {{e.lineStart}}{{e.lineEnd!==e.lineStart?'–'+e.lineEnd:''}} 行</button>
            <small v-else>历史引文 · 无行号</small></div>
        </template>
        <p v-else>{{item.status==='pending'?'本条未形成有效引用，暂不判断。':'没有找到能支持这条岗位要求的简历原句。'}}</p>
      </section>
    </div>
    <section v-if="location" ref="locationBox" class="gap-located" aria-label="冻结简历原文定位">
      <div class="job-head"><div><strong>冻结简历 #{{resume.id}} · 原文上下文</strong><small v-if="location.section">{{location.section}}</small></div><button class="subtle" type="button" @click="location=null">关闭</button></div>
      <div class="gap-source-line" v-for="line in context" :key="line.number" :class="{highlighted:line.highlight}"><small>{{line.number}}</small><code>{{line.text||' '}}</code></div>
      <small>只在本机显示原文。上方报告引文可能已遮盖常见联系方式。</small>
    </section>
    <div class="gap-explain"><section><h4>{{item.status==='pending'?'为什么未完成':'为什么这样判断'}}</h4><p>{{item.reason}}</p></section><section><h4>下一步怎么做</h4><p>{{item.suggestion}}</p></section></div>
  </article>
</template>
