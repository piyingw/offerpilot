<script setup>
import {computed} from 'vue'
import {renderResume} from './resumeMarkdown.js'
const props=defineProps({text:{type:String,default:''},styleId:{type:String,default:'campus'}})
const content=computed(()=>renderResume(props.text))
</script>
<template>
  <article class="resume-paper" :data-template="styleId" aria-label="简历排版预览">
    <div v-if="text.trim()" class="resume-content" v-html="content"></div>
    <p v-else class="resume-help">还没有内容。可导入 Markdown，或先从模板新建。</p>
  </article>
</template>
