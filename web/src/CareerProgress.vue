<script setup>
import GrowthPlans from './GrowthPlans.vue'
import ApplicationTracker from './ApplicationTracker.vue'
defineProps({request:Function,hash:String})
</script>
<template><header class="m4-intro"><small>CAREER LOG　/　个人工作空间</small><h1>成长与进度</h1><p>学习记录回答「要练什么」，投递记录回答「下一步跟进哪家公司」。两者独立保存。</p></header><nav class="m4-switch" aria-label="成长与进度分区"><a href="#growth/plans" :aria-current="hash!=='#growth/applications'?'page':undefined">技能成长计划</a><a href="#growth/applications" :aria-current="hash==='#growth/applications'?'page':undefined">求职投递跟踪</a></nav><ApplicationTracker v-if="hash==='#growth/applications'" :request="request"/><GrowthPlans v-else :request="request"/></template>
<style scoped>.m4-intro small{letter-spacing:.12em;color:#5d617a;font-weight:700}.m4-intro h1{margin-bottom:4px}.m4-intro p{margin:0;color:#535e74}.m4-switch{display:flex;flex-wrap:wrap;gap:6px;margin:16px 0 20px;border-bottom:1px solid #d5dbea}.m4-switch a{padding:8px 14px;text-decoration:none;border-bottom:3px solid transparent}.m4-switch a[aria-current]{border-color:#534bac;color:#343077;font-weight:700;background:#ebeafa;border-radius:8px 8px 0 0}</style>
