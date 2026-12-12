<script setup>
import {nextTick,ref} from 'vue'
const props=defineProps({value:{type:String,default:''},label:{type:String,required:true},single:Boolean,formatted:Boolean,removable:Boolean})
const emit=defineEmits(['accept','cancel','remove'])
const draft=ref(props.value),input=ref(null),validation=ref('')
function accept(){
  if(!draft.value.trim()){validation.value=props.removable?'请输入内容，或点「删除这条」。':'请输入内容。';return}
  emit('accept',draft.value)
}
function keyboard(event){
  if(event.isComposing||event.keyCode===229)return
  if(event.key==='Escape'){event.preventDefault();emit('cancel');return}
  if(event.target===input.value&&event.key==='Enter'&&(props.single||event.ctrlKey||event.metaKey)){event.preventDefault();accept()}
}
nextTick(()=>input.value?.focus({preventScroll:true}))
</script>
<template>
  <span class="resume-inline-editor" @keydown="keyboard">
    <label class="resume-inline-label">{{label}}
      <input v-if="single" ref="input" v-model="draft" type="text" maxlength="16000" @input="validation=''">
      <textarea v-else ref="input" v-model="draft" rows="3" maxlength="16000" @input="validation=''"></textarea>
    </label>
    <small v-if="formatted">此段原有行内格式；改字后这一段按普通文字保存，其他段落和整体排版不变。</small>
    <small v-if="validation" class="resume-over" role="alert">{{validation}}</small>
    <span class="actions"><button type="button" class="primary" @click="accept">应用修改</button><button type="button" class="subtle" @click="emit('cancel')">取消</button><button v-if="removable" type="button" class="subtle resume-remove" @click="emit('remove')">删除这条</button></span>
  </span>
</template>
