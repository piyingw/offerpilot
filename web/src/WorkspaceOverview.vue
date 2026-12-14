<script setup>
import {computed,onMounted,ref} from 'vue'
import {progressDigest} from './progressDigest.js'
import {sections,nextStep} from './workspace.js'
const props=defineProps({request:Function})
const digest=ref(null),progressError=ref(false)
async function loadProgress(){progressError.value=false;try{const [plans,apps]=await Promise.all([props.request('/api/account/growth/plans'),props.request('/api/account/applications')]);digest.value=progressDigest(plans,apps,new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai'}).format(new Date()))}catch{progressError.value=true}}
onMounted(loadProgress)
const data=ref(null),error=ref(''),busy=ref(false)
async function load(){if(busy.value)return;busy.value=true;error.value='';try{
 const sessions=await props.request('/api/interviews')
 const [resume,saved]=await Promise.all([props.request('/api/account/resume'),props.request('/api/account/saved')]);data.value={sessions,resume,saved}
}catch(e){error.value=e.message}finally{busy.value=false}}
onMounted(load)
const next=computed(()=>data.value&&nextStep(data.value.resume?.latestId,data.value.saved,data.value.sessions))
</script>
<template><h1>求职总览</h1><p v-if="error" role="alert">无法读取当前账号的数据：{{error}} <button @click="load">重试</button></p><p v-else-if="!data" role="status">正在读取你的工作空间…</p>
<template v-else><section class="ws-next"><small>NEXT STEP　/　建议下一步</small><h2>{{next.title}}</h2><p>{{next.detail}}</p><a :href="next.href">{{next.title}} →</a></section>
<div class="ws-cols"><section class="ws-card"><small>MY WORK　/　我的求职资料</small><h2>最近简历与收藏</h2><a href="#resume">{{data.resume.latestId?'最新简历 · 版本 #'+data.resume.latestId:'创建第一份简历'}} →</a><hr><a href="#jobs/saved">我的收藏（{{data.saved.length}}） →</a><p>{{data.saved[0]?.job.row.title || '还没有收藏岗位。'}}</p></section><section class="ws-card"><small>WORKLIST　/　准备事项</small><h2>面试与复盘</h2><p v-if="!data.sessions.length">还没有练习记录，可以从一场固定题面试开始。</p><p v-for="s in data.sessions.slice(0,2)" :key="s.id"><a :href="'#interviews/'+s.id">{{s.jobTitle}} · {{s.reviewState==='awaiting_confirmation'?'复盘待确认':s.state==='finished'?'已结束':'练习中'}} →</a></p><a href="#interviews">进入面试中心 →</a></section></div><section class="ws-card"><small>FOLLOW UP　/　成长与投递</small><h2>我的跟进清单</h2><p v-if="progressError" role="alert">暂时无法读取进度。<button @click="loadProgress">重试读取进度</button></p><p v-else-if="!digest">正在读取进度…</p><p v-else><a href="#growth/plans">未完成学习任务 {{digest.unfinished}} 项 →</a>　<a href="#growth/applications">我的申请 {{digest.applications}} 条 · 到期跟进 {{digest.due}} 条 →</a></p></section><h2>全部工作区</h2><div class="ws-tiles"><a v-for="[key,label,desc] in sections.slice(1)" :key="key" :href="'#'+key"><strong>{{label}} ↗</strong><span>{{desc}}</span></a></div></template></template>
