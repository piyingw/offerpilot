<script setup>
import { computed, ref, watch } from 'vue'
import GapEvidence from './GapEvidence.vue'
const props=defineProps({report:{type:Object,required:true},resume:{type:Object,required:true}})
const labels={supported:'有证据',partial:'证据不足',not_found:'未找到证据',pending:'待核对'}
const filters=[['all','全部'],...Object.entries(labels)]
const layout=ref('detail'),filter=ref('all'),selectedIndex=ref(null)
const rows=computed(()=>props.report.items.map((item,index)=>({item,index})))
const counts=computed(()=>Object.fromEntries(Object.keys(labels).map(status=>[status,rows.value.filter(r=>r.item.status===status).length])))
const visible=computed(()=>filter.value==='all'?rows.value:rows.value.filter(r=>r.item.status===filter.value))
const selected=computed(()=>visible.value.find(r=>r.index===selectedIndex.value)||(filter.value==='all'?visible.value.find(r=>r.item.status==='partial'||r.item.status==='not_found'):null)||visible.value[0])
watch(()=>props.report.id,()=>{filter.value='all';selectedIndex.value=null})
</script>
<template>
  <section class="gap-report" aria-label="岗位要求与简历对照">
    <header class="gap-report-header">
      <div><h2>岗位要求与简历对照</h2><p><strong>{{rows.length}} 条要求</strong> · {{counts.supported}} 有证据 · {{counts.partial}} 证据不足 · {{counts.not_found}} 未找到证据</p></div>
      <div class="segment" aria-label="对照布局"><button type="button" :class="{chosen:layout==='detail'}" :aria-pressed="layout==='detail'" @click="layout='detail'">逐条查看</button><button type="button" :class="{chosen:layout==='all'}" :aria-pressed="layout==='all'" @click="layout='all'">全部对照</button></div>
    </header>
    <p v-if="counts.pending" class="notice gap-pending-notice" role="status"><strong>报告未完成 · {{counts.pending}} 条待核对</strong>：这些条目没有通过校验，不等于简历没有证据。</p>
    <div class="gap-filters actions" aria-label="筛选岗位要求"><button type="button" class="subtle" v-for="[value,label] in filters" :key="value" :aria-pressed="filter===value" @click="filter=value">{{label}} · {{value==='all'?rows.length:counts[value]}}</button></div>
    <p v-if="!visible.length" class="notice">当前筛选没有条目。</p>
    <div v-else-if="layout==='detail'" class="gap-layout">
      <aside class="panel gap-directory"><h3>岗位要求 · {{visible.length}}</h3>
        <button type="button" class="subtle gap-requirement" :aria-pressed="selected.index===row.index" v-for="row in visible" :key="row.index" @click="selectedIndex=row.index"><span>{{row.item.requirement}}</span><span class="gap-status" :data-status="row.item.status">{{labels[row.item.status]}}</span></button>
      </aside>
      <GapEvidence :key="report.id+':'+selected.index" :item="selected.item" :resume="resume"/>
    </div>
    <div v-else class="wb-stack"><GapEvidence v-for="row in visible" :key="report.id+':'+row.index" :item="row.item" :resume="resume"/></div>
  </section>
</template>
