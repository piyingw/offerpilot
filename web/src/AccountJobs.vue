<script setup>
import { computed, onMounted, ref } from 'vue'

const props = defineProps({request:{type:Function,required:true},initialSaved:Boolean})
const emit = defineEmits(['changed'])
const savedOnly=ref(props.initialSaved), query=ref(''), searched=ref(''), jobs=ref([]), saved=ref([]), editor=ref(null)
const busy=ref(false), loaded=ref(false), error=ref(''), note=ref('')
const key=j=>`${j.versionId}/${j.batchId}`
const byJob=computed(()=>new Map(saved.value.map(s=>[key(s.job),s])))
const visible=computed(()=>savedOnly.value?saved.value.map(s=>s.job):jobs.value)
const label=j=>[j.row.city||'城市未注明',({intern:'实习',full_time:'全职'})[j.row.employmentType],j.row.hiringTrack==='campus'?'校招':''].filter(Boolean).join(' · ')
function safeSource(raw){try {const url=new URL(raw);return ['https:','http:'].includes(url.protocol)&&!url.username&&!url.password?url.href:null}catch{return null}}
const send=(path,method,data)=>props.request(path,{method,...(data?{body:JSON.stringify(data)}:{})})
async function run(fn){if(busy.value)return;busy.value=true;error.value='';note.value='';try{await fn()}catch(e){error.value=e.message||'无法完成请求，请重试。'}finally{busy.value=false}}
async function load(){const term=query.value.trim();const [j,s]=await Promise.all([props.request('/api/account/jobs?q='+encodeURIComponent(term)),props.request('/api/account/saved')]);jobs.value=j;saved.value=s;searched.value=term;loaded.value=true}
onMounted(()=>run(load))
function selectTab(isSaved){if(busy.value||savedOnly.value===isSaved)return;if(editor.value&&!window.confirm('切换列表会放弃尚未保存的 JD 补充，确定继续？'))return;editor.value=null;savedOnly.value=isSaved;note.value=''}
async function toggle(j){const previous=byJob.value.get(key(j));if(previous){if((previous.userResponsibilities||previous.userRequirements)&&!window.confirm('取消收藏也会删除这条收藏的私人 JD 补充，确定继续？'))return;await send(`/api/account/saved/${previous.id}`,'DELETE');saved.value=saved.value.filter(s=>s.id!==previous.id);note.value='已取消收藏。原始岗位未改变。'}else{const record=await send('/api/account/saved','POST',{versionId:j.versionId,batchId:j.batchId});saved.value=[record,...saved.value];note.value='已加入我的收藏。'}emit('changed')}
function edit(s){editor.value={id:s.id,responsibilities:s.userResponsibilities,requirements:s.userRequirements}}
async function update(){const {id,responsibilities,requirements}=editor.value;const result=await send(`/api/account/saved/${id}/jd`,'PUT',{responsibilities,requirements});saved.value=saved.value.map(s=>s.id===id?result:s);editor.value=null;note.value='私人 JD 补充已保存，原始岗位未改变。';emit('changed')}
</script>
<template>
  <section class="account-jobs">
    <header><p class="eyebrow">OPPORTUNITIES　/　岗位发现</p><h1>岗位库</h1><p>搜索已导入的岗位快照。收藏和 JD 补充只保存在你的账号下。</p></header>
    <div class="jobs-tabs" aria-label="选择岗位列表"><button type="button" :aria-pressed="!savedOnly" :disabled="busy" @click="selectTab(false)">公共岗位库</button><button type="button" :aria-pressed="savedOnly" :disabled="busy" @click="selectTab(true)">我的收藏<span v-if="loaded"> · {{saved.length}}</span></button></div>
    <form v-if="!savedOnly" class="jobs-search" @submit.prevent="run(load)"><label for="catalog-q">关键词</label><div><input id="catalog-q" v-model="query" maxlength="150" placeholder="岗位、公司、城市或技能，例如 Java" :disabled="busy"><button class="jobs-primary" :disabled="busy">搜索岗位</button></div><small>检索已有快照，最多展示 100 条；不代表全国全部在招岗位。</small></form>
    <p v-if="error" role="alert" class="jobs-error">{{error}} <button v-if="!editor" type="button" :disabled="busy" @click="run(load)">重新读取列表</button></p><p v-if="busy||note" role="status">{{busy?'正在读取或保存…':note}}</p>
    <template v-if="loaded"><h2>{{savedOnly?'已收藏岗位':searched?`“${searched}”的搜索结果`:'公共岗位快照'}} <small>（{{visible.length}}）</small></h2><div v-if="!visible.length" class="jobs-card"><p>{{savedOnly?'还没有收藏岗位。':'已接入来源未找到符合条件的岗位。'}}</p><button v-if="savedOnly" @click="selectTab(false)">去公共岗位库</button></div>
    <article v-for="j in visible" :key="key(j)" class="jobs-card">
      <small>{{j.kind==='simulated'?'模拟岗位 · 仅供练习':'授权快照 · 非实时'}}　/　{{j.sourceKey}} · {{j.snapshotOn}}</small><h3>{{j.row.title}}</h3><p>{{j.row.company}} · {{label(j)}}</p>
      <details><summary>查看岗位职责和任职要求</summary><strong>原始职责</strong><p>{{j.row.responsibilities||'来源未提供'}}</p><strong>原始任职要求</strong><p>{{j.row.requirements||'来源未提供'}}</p></details>
      <template v-if="savedOnly && byJob.get(key(j))"><template v-if="byJob.get(key(j)).userResponsibilities || byJob.get(key(j)).userRequirements"><strong>我的 JD 补充</strong><p v-if="byJob.get(key(j)).userResponsibilities">职责：{{byJob.get(key(j)).userResponsibilities}}</p><p v-if="byJob.get(key(j)).userRequirements">要求：{{byJob.get(key(j)).userRequirements}}</p></template>
      <form v-if="editor?.id===byJob.get(key(j)).id" class="jobs-edit" @submit.prevent="run(update)"><label>补充岗位职责<textarea v-model="editor.responsibilities" maxlength="8000" :disabled="busy" rows="3"></textarea></label><label>补充任职要求<textarea v-model="editor.requirements" maxlength="8000" :disabled="busy" rows="3"></textarea></label><small>清空并保存可以删除补充，不会修改原始 JD。</small><div class="jobs-actions"><button class="jobs-primary" :disabled="busy">保存 JD 补充</button><button type="button" :disabled="busy" @click="editor=null">取消编辑</button></div></form></template>
      <div class="jobs-actions"><a v-if="safeSource(j.row.sourceUrl)" :href="safeSource(j.row.sourceUrl)" target="_blank" rel="noopener noreferrer">查看原链接 ↗</a><button v-if="savedOnly" type="button" :disabled="busy||!!editor" @click="edit(byJob.get(key(j)))">补充 JD</button><button type="button" :disabled="busy||!!editor" @click="run(()=>toggle(j))">{{byJob.has(key(j))?'取消收藏':'收藏岗位'}}</button></div>
    </article></template>
  </section>
</template>
<style scoped>
.account-jobs{display:grid;gap:15px;min-width:0;color:#19243a}.account-jobs :is(h1,h2,h3,p){margin:0}.account-jobs small,.account-jobs header p{color:#53627a}.account-jobs small{font-size:.82rem}.jobs-tabs,.jobs-actions,.jobs-search div{display:flex;align-items:center;flex-wrap:wrap;gap:8px}.account-jobs :is(button,input,textarea){font:inherit;border:1px solid #bbc3d3;border-radius:8px;padding:7px 12px;background:#fff;color:#24314b}.account-jobs button[aria-pressed=true],.account-jobs button.jobs-primary{background:#454096;border-color:#454096;color:white}.account-jobs button:disabled{opacity:.65}.jobs-search,.jobs-card{border:1px solid #d6dce7;background:white;border-radius:14px;padding:clamp(14px,2vw,22px);min-width:0}.jobs-search,.jobs-card,.jobs-edit,.jobs-edit label{display:grid;gap:9px}.jobs-search input{flex:1;min-width:0}.jobs-card p{white-space:pre-wrap;overflow-wrap:anywhere}.jobs-card small,.jobs-card h3{overflow-wrap:anywhere}.jobs-card details{border-top:1px solid #e1e4ec;padding:6px 0}.jobs-card details strong{display:block;margin-top:7px}.jobs-card summary{cursor:pointer}.jobs-edit textarea{width:100%;box-sizing:border-box;resize:vertical}.jobs-error{color:#893722}.jobs-card a{color:#443d9d}.jobs-actions{margin-top:4px}
</style>
