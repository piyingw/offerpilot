<script setup>
import {computed,onMounted,ref} from 'vue'
const props=defineProps({confirmation:{type:Object,required:true},workbench:{type:Object,required:true},busy:Boolean})
const emit=defineEmits(['accept','cancel'])
const authorized=computed(()=>props.workbench.jobSnapshot.job.kind==='authorized')
const permission=ref(false), box=ref(null)
onMounted(()=>box.value?.scrollIntoView({block:'nearest'}))
const source={responsibilities:'原始职责',requirements:'原始任职要求',user_responsibilities:'用户补充职责',user_requirements:'用户补充要求'}
</script>
<template>
  <section ref="box" class="panel form gap-disclosure" aria-label="DeepSeek 外发确认">
    <h3>发送前核对 · {{confirmation.title || (confirmation.kind?'生成求职材料':'岗位差距分析')}}</h3>
    <p>同意后，以下资料将用于 DeepSeek 请求，可能产生费用。仅遮盖常见邮箱、手机号和证件号码，请先确认没有其他不愿发送的敏感信息。打开这个预览没有向 DeepSeek 发送内容。</p>
    <details><summary>查看脱敏片段 · 简历 {{confirmation.inputs.resumeFragments.length}} 段 · JD {{confirmation.inputs.jdFragments.length}} 段</summary>
      <div class="gap-columns disclosure-quotes">
        <section class="gap-quote"><h4>冻结简历 #{{workbench.resume.id}}</h4><ol><li v-for="part in confirmation.inputs.resumeFragments" :key="part.id"><small v-if="part.section">{{part.section}}</small>{{part.text}}</li></ol></section>
        <section class="gap-quote"><h4>冻结岗位 JD</h4><ol><li v-for="part in confirmation.inputs.jdFragments" :key="part.id"><small>{{source[part.source]}}</small>{{part.text}}</li></ol></section>
      </div>
    </details>
    <p v-if="confirmation.focus"><strong>本场额外使用的复练重点：</strong>{{confirmation.focus.previewTitle}}（不携带旧问答）</p>
    <label v-if="authorized" class="check"><input type="checkbox" v-model="permission">我已另行取得岗位来源许可，允许向 DeepSeek 提交这份 JD。</label>
    <div class="actions"><button class="primary" type="button" :disabled="busy||(authorized&&!permission)" @click="emit('accept',{allowProvider:true,allowJobDisclosure:authorized&&permission})">{{confirmation.actionLabel || '同意并发送给 DeepSeek'}}</button><button type="button" class="subtle" :disabled="busy" @click="emit('cancel')">取消，不发送</button></div>
  </section>
</template>
