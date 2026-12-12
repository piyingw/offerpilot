<script setup>
import {computed,nextTick,ref,watch} from 'vue'
import ResumeInlineField from './ResumeInlineField.vue'
import {resumeLimit,resumeSize} from './resumeMarkdown.js'
import {insertResumeItem,removeResumeItem,replaceResumeField,visualResume} from './resumeVisual.js'
const props=defineProps({text:{type:String,required:true},styleId:{type:String,required:true},disabled:Boolean})
const emit=defineEmits(['update:text','editing','starter'])
const blocks=computed(()=>visualResume(props.text))
const active=ref(null), root=ref(null), warning=ref('')
const partial=computed(()=>blocks.value.some(b=>b.kind==='readonly'||b.items?.some(r=>!r.field)))
watch(()=>props.text,()=>{if(active.value)close();warning.value=''})
function open(key){if(props.disabled||active.value!==null)return;warning.value='';active.value=key;emit('editing',true)}
async function close(key){active.value=null;emit('editing',false);if(key){await nextTick();root.value?.querySelector(`[data-resume-control="${key}"]`)?.focus({preventScroll:true})}}
function accept(next,key){
  if(resumeSize(next)>resumeLimit){warning.value='简历修改后超过 16,000 字符，请精简这一段。';return}
  warning.value='';close(key);if(next!==props.text)emit('update:text',next)
}
function remove(field){
  if(window.confirm('删除这一条经历？提交保存前不会修改历史版本。'))accept(removeResumeItem(props.text,field))
}
const blocked=key=>props.disabled||(active.value!==null&&active.value!==key)
</script>
<template>
  <article ref="root" class="resume-paper resume-visual" :data-template="styleId" aria-label="可编辑简历预览">
    <div v-if="blocks.length" class="resume-content">
      <template v-for="block in blocks" :key="block.key">
        <template v-if="block.field">
        <component :is="block.tag" :class="{'resume-field-active':active===block.key}">
          <ResumeInlineField v-if="active===block.key" :key="block.key" :value="block.field.plain" :single="block.kind==='heading'" :formatted="block.field.formatted" :label="block.tag==='h1'?'编辑姓名或简历标题':block.kind==='heading'?'编辑小标题':'编辑段落'" @accept="accept(replaceResumeField(text,block.field,$event),block.key)" @cancel="close(block.key)" />
          <button v-else type="button" class="resume-edit-target" :data-resume-control="block.key" :disabled="blocked(block.key)" @click="open(block.key)"><span v-html="block.html"></span><span class="resume-edit-hint" aria-hidden="true">编辑</span></button>
        </component>
        <template v-if="block.anchor">
          <ResumeInlineField v-if="active===block.key+'-empty'" label="新条目" @accept="accept(insertResumeItem(text,block.anchor,$event))" @cancel="close(block.key+'-empty')" />
          <button v-else type="button" class="resume-add" :disabled="blocked(block.key+'-empty')" :data-resume-control="block.key+'-empty'" @click="open(block.key+'-empty')">＋ 添加一条</button>
        </template>
        </template>
        <template v-else-if="block.kind==='list'">
          <component :is="block.tag" :start="block.start">
            <li v-for="item in block.items" :key="item.key">
              <ResumeInlineField v-if="active===item.key" :key="item.key" :value="item.field.plain" :formatted="item.field.formatted" removable label="编辑经历条目" @accept="accept(replaceResumeField(text,item.field,$event),item.key)" @cancel="close(item.key)" @remove="remove(item.field)" />
              <button v-else-if="item.field" type="button" class="resume-edit-target" :disabled="blocked(item.key)" :data-resume-control="item.key" @click="open(item.key)"><span v-html="item.html"></span><span class="resume-edit-hint" aria-hidden="true">编辑</span></button>
              <span v-else v-html="item.html"></span>
            </li>
            <li v-if="active===block.key"><ResumeInlineField label="新条目" @accept="accept(insertResumeItem(text,block.anchor,$event))" @cancel="close(block.key)" /></li>
          </component>
          <button v-if="active!==block.key" class="resume-add" type="button" :disabled="blocked(block.key)" :data-resume-control="block.key" @click="open(block.key)">＋ 添加一条</button>
        </template>
        <div v-else class="resume-visual-readonly" v-html="block.html"></div>
      </template>
    </div>
    <div v-else class="resume-visual-empty"><p>还没有简历。从选中的模板开始，就可以直接在这里填写。</p><button class="primary" type="button" :disabled="disabled" @click="emit('starter')">用选中模板新建</button></div>
    <p v-if="partial" class="resume-visual-note">表格、复杂列表或含链接图片的段落原样保留；如需修改这些内容，可用高级编辑。</p>
    <p v-if="warning" class="notice danger" role="alert">{{warning}}</p>
  </article>
</template>
