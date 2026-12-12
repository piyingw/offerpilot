<script setup>
import { computed, ref } from 'vue'
const props=defineProps({item:{type:Object,required:true},busy:Boolean,editing:Boolean})
const emit=defineEmits(['confirm','close'])
const text=ref(props.editing?props.item.text:props.item.generatedText)
const title=computed(()=>props.item.kind==='cover_letter'?'求职信':'定制简历要点')
</script>
<template>
  <form class="panel form wb-editor" @submit.prevent="emit('confirm',text)">
    <h3>{{editing?'编辑':'确认预览'}} · {{title}}</h3>
    <div class="wb-grid">
      <div><strong>生成原稿（只读）</strong><pre class="wb-text">{{item.generatedText}}</pre></div>
      <label>用户可编辑稿<textarea v-model="text" rows="9" maxlength="24000" required :disabled="busy"></textarea></label>
    </div>
    <p>生成稿仅重排简历片段和固定语句。你补写的内容会标为「用户编辑」，不代表 AI 已核验。</p>
    <details v-if="item.evidence.length||item.missing.length"><summary>查看选用证据与待补事实</summary>
      <ul><li v-for="f in item.evidence" :key="f.id">简历 {{f.id}}：{{f.text}}</li></ul>
      <ul><li v-for="f in item.missing" :key="f.id">待补 {{f.id}}：{{f.text}}</li></ul>
    </details>
    <div class="actions"><button class="primary" :disabled="busy||!text.trim()">{{editing?'保存编辑':'确认另存'}}</button><button class="subtle" type="button" :disabled="busy" @click="emit('close')">{{editing?'放弃编辑':'关闭预览'}}</button></div>
  </form>
</template>
