<script setup>
import {computed,onMounted,ref} from 'vue'
import WorkbenchPage from './WorkbenchPage.vue'
const props=defineProps({request:Function,page:String})
const saved=ref([]),chosen=ref(null),error=ref(''),loading=ref(true)
const target=computed(()=>saved.value.find(s=>s.id===chosen.value))
async function load(){error.value='';loading.value=true;try{saved.value=await props.request('/api/account/saved');chosen.value=saved.value[0]?.id??null}catch(e){error.value=e.message}finally{loading.value=false}}
onMounted(load)
const request=(path,opts)=>props.request(path.replace(/^\/api\/(workbenches|resume)(?=\/|$)/,'/api/account/$1'),opts)
const go=hash=>location.hash=hash
</script>
<template><h1>{{page==='match'?'岗位匹配':'求职材料'}}</h1><section class="ws-card"><h2>目标岗位</h2><p v-if="loading">正在读取收藏…</p><p v-else-if="error" role="alert">{{error}} <button @click="load">重试</button></p><label v-else-if="saved.length">从我的收藏选择 <select v-model="chosen"><option v-for="s in saved" :key="s.id" :value="s.id">{{s.job.row.title}} · {{s.job.row.company}}</option></select></label><p v-else>要创建新快照，请先<a href="#jobs">收藏一个岗位</a>，并准备好<a href="#resume">自己的简历</a>。已有快照仍可打开。</p></section><WorkbenchPage :key="chosen" :request="request" :target="target" :account-pane="page==='match'?'gap':'material'" @resume="go('resume')" @saved="go('jobs/saved')"/></template>
