<script setup>
import {computed,onMounted,onBeforeUnmount,ref} from 'vue'
import {routeOf,sections} from './workspace.js'
import logo from './assets/offer-signal-cut.svg'
import CareerProgress from './CareerProgress.vue'
import AccountPreparation from './AccountPreparation.vue'
import AccountJobs from './AccountJobs.vue'
import ResumePage from './ResumePage.vue'
import AccountInterviewHub from './AccountInterviewHub.vue'
import WorkspaceOverview from './WorkspaceOverview.vue'
import './workspace.css'
const props=defineProps({request:Function,profile:Object})
const hash=ref(location.hash),page=computed(()=>routeOf(hash.value)),label=computed(()=>sections.find(([k])=>k===page.value)?.[1]||'账号资料')
const revision=ref(0)
const sync=()=>{revision.value++;hash.value=location.hash; document.title=label.value+' · OfferPilot'}
onMounted(()=>{document.title=label.value+' · OfferPilot';window.addEventListener('hashchange',sync)});onBeforeUnmount(()=>window.removeEventListener('hashchange',sync))
const resumeRequest=(path,opts)=>props.request(path.replace('/api/resume','/api/account/resume'),opts)
</script>
<template><div class="ws-shell"><aside class="ws-rail"><div class="ws-logo"><img :src="logo" alt="offer"><span>个人求职平台</span></div><small>WORKSPACE　/　工作空间</small><nav aria-label="工作空间导航"><a v-for="([key,name],i) in sections" :key="key" :href="'#'+key" :aria-current="page===key?'page':undefined"><b aria-hidden="true">0{{i+1}}</b>{{name}}</a></nav></aside><div class="ws-body"><header class="ws-bar"><span>工作空间　/　<strong>{{label}}</strong></span><a href="#account" :aria-current="page==='account'?'page':undefined">{{profile.nickname||'我的账号'}} · 账号资料</a></header><div class="ws-content"><slot name="messages"/><WorkspaceOverview v-if="page==='overview'" :request="request"/><CareerProgress v-else-if="page==='growth'" :hash="hash" :request="request"/><AccountJobs v-else-if="page==='jobs'" :key="hash" :initial-saved="hash==='#jobs/saved'" :request="request"/><ResumePage v-else-if="page==='resume'" :request="resumeRequest" account-mode/><AccountInterviewHub v-else-if="page==='interviews'" :key="revision" :request="request"/><slot v-else-if="page==='account'"/><AccountPreparation v-else :key="page" :page="page" :request="request"/></div></div></div></template>
