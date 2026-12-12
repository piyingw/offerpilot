<script setup>
import { computed } from 'vue'
const props = defineProps({ hit: { type: Object, required: true }, pending: Boolean, busy: Boolean, disabled: Boolean, saved: Boolean })
defineEmits(['toggle-save'])
const job = computed(() => props.hit.job)
const row = computed(() => job.value.row)
const nature = computed(() => [row.value.employmentType === 'intern' ? '实习' : row.value.employmentType === 'full_time' ? '全职' : '性质未知', row.value.hiringTrack === 'campus' ? '校招' : ''].filter(Boolean).join(' · '))
</script>

<template>
  <article class="job-card">
    <div class="job-head">
      <div><div class="job-company">{{ row.company }}</div><h3>{{ row.title }}</h3></div>
      <span class="badge" :class="pending ? 'warning' : 'success'">{{ pending ? '待核实' : '严格匹配' }}</span>
    </div>
    <div class="tags"><span>{{ row.city || '工作城市未知' }}</span><span>{{ nature }}</span><span :class="{ amber: !hit.hasAnalyzableJd }">{{ hit.hasAnalyzableJd ? 'JD 可分析' : '待补 JD' }}</span></div>
    <p class="evidence">{{ (pending ? hit.unresolved : hit.evidence).join(' / ') }}</p>
    <details>
      <summary>查看岗位职责和任职要求</summary>
      <div class="jd-read"><div><strong>职责</strong><p>{{ row.responsibilities || '未提供' }}</p></div><div><strong>任职要求</strong><p>{{ row.requirements || '未提供' }}</p></div></div>
    </details>
    <div class="job-footer">
      <div><small>{{ job.sourceKey }} · {{ job.snapshotOn }} 快照</small><small v-if="row.expiresOn">来源有效期至 {{ row.expiresOn }} · 非实时</small><small v-else>在招状态未核实</small></div>
      <a v-if="row.sourceUrl" :href="row.sourceUrl" target="_blank" rel="noopener noreferrer">原链接 ↗</a>
      <button class="subtle" type="button" :disabled="disabled" @click="$emit('toggle-save', job)">{{ busy ? '处理中…' : saved ? '取消收藏' : '收藏岗位' }}</button>
    </div>
  </article>
</template>
