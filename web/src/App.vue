<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import JobCard from './JobCard.vue'
import ResumePage from './ResumePage.vue'
import WorkbenchPage from './WorkbenchPage.vue'
import offerWordmark from './assets/offer-signal-cut.svg'
import {clearInterviewHash,interviewFromHash} from './interviewRoute.js'

const sections = [{id:'search', icon:'⌕', label:'岗位搜索'}, {id:'import', icon:'⇧', label:'数据导入'}, {id:'saved', icon:'☆', label:'已存岗位'}, {id:'resume', icon:'▤', label:'简历中心'}, {id:'workbench', icon:'▣', label:'求职工作台'}]
const examples = ['全国 Java 后端实习，优先 Spring Boot', '杭州 Java 开发校招']
const initialInterview=ref(interviewFromHash(window.location.hash))
const tab = ref(initialInterview.value?'workbench':'search')
const workbenchTarget = ref(null)
const kind = ref('simulated')
const query = ref(examples[0])
const batches = ref([])
const searchResult = ref(null)
const searchBusy = ref(false)
const searchError = ref('')
const dataError = ref('')
const importBusy = ref(false)
const importMessage = ref('')
const importError = ref('')
const saved = ref([])
const savedError = ref('')
const saving = ref(null)
const removing = ref(null)
const savedLoading = ref(false)
const editor = ref(null)
const updateBusy = ref(false)
const resultTab = ref('strict')
const cityFilter = ref('')
const selectedFile = ref(null)
const flash = ref('')
const epoch = ref(0)
const local = { 'X-Career-Local': '1' }
const kindLabel = computed(() => kind.value === 'simulated' ? '模拟岗位库' : '授权岗位库')
const today = () => {
  const parts = new Intl.DateTimeFormat('en', { timeZone:'Asia/Shanghai', year:'numeric', month:'2-digit', day:'2-digit' }).formatToParts(new Date())
  const part = type => parts.find(item => item.type === type).value
  return `${part('year')}-${part('month')}-${part('day')}`
}
const form = reactive({kind:'authorized', sourceKey:'', snapshotOn:today(), rightsNote:'', rightsAccepted:false})
const visibleHits = computed(() => (searchResult.value?.[resultTab.value] || []).filter(h => !cityFilter.value || h.job.row.city === cityFilter.value))
const cities = computed(() => [...new Set([...(searchResult.value?.strict || []), ...(searchResult.value?.pending || [])].map(h => h.job.row.city).filter(Boolean))].sort())
const keyOf = job => `${job.versionId}:${job.batchId}`
const savedByJob = computed(() => new Map(saved.value.map(item => [keyOf(item.job), item])))
const collectionBusy = computed(() => savedLoading.value || saving.value !== null || removing.value !== null || updateBusy.value)
const latest = computed(() => batches.value[0]?.snapshotOn || '尚未导入')

async function request(path, options = {}) {
  const headers = { ...local, ...(options.body && !(options.body instanceof FormData) ? {'Content-Type':'application/json'} : {}) }
  const res = await fetch(path, {...options, headers})
  if (res.status === 204) return null
  const payload = await res.json().catch(() => null)
  if (!res.ok || payload === null) throw new Error(payload?.error || '服务暂时不可用，请确认本地服务已启动。')
  return payload
}
async function loadBatches() {
  const selected = kind.value
  try {
    const list = await request(`/api/batches?kind=${selected}`)
    if (kind.value === selected) { batches.value = list; dataError.value = '' }
  } catch (err) {
    if (kind.value === selected) { batches.value = []; dataError.value = err.message }
  }
}
async function loadSaved() {
  if (collectionBusy.value) return
  savedLoading.value = true
  try { saved.value = await request('/api/saved'); savedError.value = '' }
  catch (err) { savedError.value = err.message }
  finally { savedLoading.value = false }
}
watch(kind, () => {
  epoch.value += 1; searchBusy.value = false; searchResult.value = null; searchError.value = ''; batches.value = []; cityFilter.value = ''
  loadBatches()
})
onMounted(() => { loadBatches(); loadSaved() })
function show(page, target = null) {
  if (page !== 'workbench' || target) { clearInterviewHash(); initialInterview.value=null }
  tab.value = page; flash.value = ''; workbenchTarget.value = target
  if (page === 'saved') loadSaved()
}
async function search() {
  if (!query.value.trim() || searchBusy.value) return
  const ticket = ++epoch.value
  searchBusy.value = true; searchResult.value = null; searchError.value = ''; cityFilter.value = ''; resultTab.value = 'strict'; flash.value = ''
  try {
    const response = await request('/api/search', {method:'POST', body:JSON.stringify({query:query.value, kind:kind.value})})
    if (ticket === epoch.value) { searchResult.value = response; if (!response.strict.length && response.pending.length) resultTab.value = 'pending' }
  } catch (err) { if (ticket === epoch.value) searchError.value = err.message }
  finally { if (ticket === epoch.value) searchBusy.value = false }
}
async function upload(file, meta) {
  const uploadForm = new FormData()
  uploadForm.append('file', file, file.name || 'jobs.csv')
  for (const [key, value] of Object.entries(meta)) uploadForm.append(key, String(value))
  const result = await request('/api/imports', {method:'POST', body:uploadForm})
  if (kind.value !== meta.kind) kind.value = meta.kind
  else await loadBatches()
  return result
}
async function submitFile() {
  if (!selectedFile.value) { importError.value = '请先选择 CSV 文件。'; return }
  importBusy.value = true; importError.value = ''; importMessage.value = ''
  try {
    const report = await upload(selectedFile.value, form)
    importMessage.value = report.replay ? `批次 #${report.batchId} 已存在，没有重复导入。` : `批次 #${report.batchId}：${report.rows} 条，新增 ${report.created}、更新 ${report.updated}、未变 ${report.unchanged}。`
  } catch (err) { importError.value = err.message }
  finally { importBusy.value = false }
}
async function seed() {
  importBusy.value = true; importError.value = ''; searchError.value = ''
  try {
    const res = await fetch('/jobs-demo.csv')
    if (!res.ok) throw new Error('找不到随项目提供的模拟 CSV。')
    const report = await upload(new File([await res.blob()], 'jobs-demo.csv', {type:'text/csv'}), {kind:'simulated', sourceKey:'career-demo', snapshotOn:today()})
    query.value = examples[0]; tab.value = 'search'
    await search()
    flash.value = `已载入模拟批次 #${report.batchId}，样例均为虚构岗位。`
  } catch (err) { searchError.value = err.message; importError.value = err.message }
  finally { importBusy.value = false }
}
async function save(job) {
  const {versionId, batchId} = job
  saving.value = keyOf(job); flash.value = ''; searchError.value = ''; savedError.value = ''
  try {
    const item = await request('/api/saved', {method:'POST', body:JSON.stringify({versionId, batchId})})
    if (!savedByJob.value.has(keyOf(job))) saved.value = [item, ...saved.value]
    flash.value = '已收藏，可到「已存岗位」补充 JD。'
  } catch (err) { searchError.value = err.message }
  finally { saving.value = null }
}
async function unsave(item) {
  if (collectionBusy.value) return
  const hasDraft = editor.value?.id === item.id && (editor.value.responsibilities.trim() || editor.value.requirements.trim())
  if ((item.userResponsibilities || item.userRequirements || hasDraft) &&
      !window.confirm('取消收藏会删除这条收藏的 JD 补录，原始岗位和已建立的工作台不会删除。确定取消收藏吗？')) return
  removing.value = item.id; flash.value = ''; searchError.value = ''; savedError.value = ''
  try {
    await request(`/api/saved/${item.id}`, {method:'DELETE'})
    saved.value = saved.value.filter(row => row.id !== item.id)
    if (editor.value?.id === item.id) editor.value = null
    flash.value = '已取消收藏。原始岗位仍可搜索，已建立的工作台不受影响。'
  } catch (err) {
    if (tab.value === 'saved') savedError.value = err.message
    else searchError.value = err.message
  } finally { removing.value = null }
}
function toggleSave(job) {
  if (collectionBusy.value) return
  const item = savedByJob.value.get(keyOf(job))
  return item ? unsave(item) : save(job)
}
function openEditor(item) { savedError.value = ''; editor.value = {id:item.id, responsibilities:item.userResponsibilities, requirements:item.userRequirements} }
async function saveJd() {
  const edit = editor.value
  if (!edit || collectionBusy.value) return
  updateBusy.value = true; savedError.value = ''
  try {
    const item = await request(`/api/saved/${edit.id}/jd`, {method:'PUT', body:JSON.stringify({responsibilities:edit.responsibilities, requirements:edit.requirements})})
    saved.value = saved.value.map(row => row.id === item.id ? item : row)
    editor.value = null; flash.value = '已保存用户补录，原始岗位版本保持不变。'
  } catch (err) { savedError.value = err.message }
  finally { updateBusy.value = false }
}
</script>

<template>
  <div class="layout">
    <aside class="rail">
      <div class="brand">
        <img class="brand-wordmark" :src="offerWordmark" width="116" height="41" alt="offer">
        <span class="brand-caption">职迹 · 求职工作台</span>
      </div>
      <div class="rail-label">工作台</div>
      <nav aria-label="工作台">
        <button v-for="section in sections" :key="section.id" :class="{active: tab === section.id}" :aria-current="tab === section.id ? 'page' : undefined" @click="show(section.id)"><span aria-hidden="true" class="nav-icon">{{ section.icon }}</span>{{ section.label }}</button>
      </nav>
      <div class="rail-note"><span class="mode-dot"></span> 本地演示 <p>只搜索已导入的数据。<br>不连接招聘网站。</p></div>
    </aside>
    <main>
      <header class="top"><span>个人求职工作台 <span class="top-divider">/</span> {{ sections.find(s => s.id === tab).label }}</span><span class="eyebrow top-tag">M2 · 求职工作台</span></header>
      <div class="content">
        <div v-if="flash" class="notice positive" role="status">{{ flash }}</div>
        <template v-if="tab === 'search'">
          <section class="hero">
            <p class="eyebrow"><span></span> 岗位发现 / LOCAL CATALOG</p>
            <h1>从目标出发，<br class="mobile-only">找到对得上的岗位。</h1>
            <p>说出想找的岗位，Agent 会先按硬条件搜索，结果不足再用同义词补搜。每一次查询都可查看。</p>
            <form class="search-box" @submit.prevent="search">
              <span class="search-mark" aria-hidden="true">⌕</span><input v-model="query" :disabled="searchBusy" maxlength="200" required aria-label="求职目标" placeholder="例如：全国 Java 后端实习，优先 Spring Boot">
              <button type="submit" class="primary" :disabled="searchBusy">{{ searchBusy ? '搜索中…' : '搜索岗位' }} <span aria-hidden="true">↗</span></button>
            </form>
            <div class="examples"><span>试试</span><button v-for="example in examples" :key="example" type="button" :disabled="searchBusy" @click="query=example; search()">{{ example }}</button></div>
          </section>
          <section class="data-bar" aria-label="数据范围">
            <div><small>当前数据范围</small><label class="visually-hidden" for="catalog">岗位库类型</label><select id="catalog" v-model="kind"><option value="simulated">模拟岗位库</option><option value="authorized">授权岗位库</option></select></div>
            <div><small>已导入批次</small><strong>{{ dataError ? '无法读取' : batches.length }}</strong></div>
            <div><small>最新快照</small><strong>{{ dataError ? '无法读取' : latest }}</strong></div>
            <span class="badge warning">非实时数据</span>
          </section>
          <div v-if="dataError" class="notice warning" role="status">无法读取导入批次：{{ dataError }}</div>
          <div v-if="searchError" class="notice danger" role="alert">{{ searchError }}</div>
          <div v-if="searchBusy" class="blank panel" role="status"><span class="loader"></span> 正在查询 {{ kindLabel }}…</div>
          <section v-else-if="searchResult" class="result-layout">
            <div>
              <div class="section-head"><div><p class="eyebrow">岗位结果</p><h2>找到与你条件相符的岗位</h2></div></div>
              <div v-if="searchResult.message" class="notice" :class="['error','partial'].includes(searchResult.status) ? 'danger' : 'warning'" role="status">{{ searchResult.message }}</div>
              <template v-if="searchResult.strict.length || searchResult.pending.length">
                <div class="filters"><div class="segment"><button type="button" :class="{chosen:resultTab==='strict'}" @click="resultTab='strict'">严格匹配 {{ searchResult.strict.length }}</button><button type="button" :class="{chosen:resultTab==='pending'}" @click="resultTab='pending'">待核实 {{ searchResult.pending.length }}</button></div>
                  <select v-model="cityFilter" aria-label="筛选结果城市"><option value="">全部结果城市</option><option v-for="city in cities" :key="city">{{ city }}</option></select></div>
                <div class="cards"><JobCard v-for="hit in visibleHits" :key="hit.job.versionId" :hit="hit" :pending="resultTab==='pending'" :busy="saving === keyOf(hit.job) || (removing !== null && removing === savedByJob.get(keyOf(hit.job))?.id)" :disabled="collectionBusy" :saved="savedByJob.has(keyOf(hit.job))" @toggle-save="toggleSave" /></div>
                <p v-if="!visibleHits.length" class="blank panel">当前筛选没有岗位。</p>
              </template>
              <div v-else-if="searchResult.status==='no_data'" class="blank panel"><p>可以先导入允许使用的 CSV，或用合成样例试跑。</p><button class="subtle" @click="show('import')">前往数据导入</button></div>
            </div>
            <aside class="panel trace" aria-label="搜索执行记录">
              <p class="eyebrow">执行记录</p><h2>Agent 搜索路径</h2><p class="evidence">本次目标：{{ searchResult.query }}</p>
              <div v-if="searchResult.intent" class="tags"><span>{{ searchResult.intent.city || '全国' }}</span><span>{{ searchResult.intent.nature === 'intern' ? '实习' : '校招' }}</span><span v-if="searchResult.intent.preferSpringBoot">优先 Spring Boot</span></div>
              <div v-for="round in searchResult.rounds" :key="round.number" class="trace-step"><span>{{ String(round.number).padStart(2, '0') }}</span><div><strong>{{ round.number===1 ? '首轮搜索' : '同义词补搜' }}</strong><p>{{ round.terms.join(' · ') }}</p><small>{{ round.status==='error' ? round.error : `${round.reason}；新增 ${round.addedStrict} 条严格匹配` }}</small></div></div>
              <div class="trace-sources"><strong>查询使用的数据快照</strong><p v-for="batch in searchResult.batches" :key="batch.id">#{{ batch.id }} {{ batch.sourceKey }} · {{ batch.snapshotOn }}</p><p v-if="!searchResult.batches.length">暂无执行快照。</p></div>
            </aside>
          </section>
          <div v-else class="blank panel"><p class="eyebrow">开始使用</p><h2>先体验一次完整搜索</h2><p>内置虚构岗位用于演示补搜与筛选，不是实际招聘信息。</p><button class="primary" :disabled="importBusy" @click="seed">{{ importBusy ? '准备中…' : '导入模拟数据并搜索' }}</button></div>
        </template>
        <template v-else-if="tab === 'import'">
          <div class="page-title"><p class="eyebrow">数据 / CSV</p><h1>导入岗位快照</h1><p>导入已获准使用的文件，或先试一份合成样例。每批保留来源与日期。</p></div>
          <div class="form-grid"><form class="panel form" @submit.prevent="submitFile">
            <h2>上传 CSV</h2>
            <label>数据类型<select v-model="form.kind"><option value="authorized">授权数据</option><option value="simulated">模拟数据</option></select></label>
            <label>来源标识<input v-model="form.sourceKey" required maxlength="80" placeholder="例如：school-career"></label>
            <label>快照日期<input v-model="form.snapshotOn" type="date" required :max="today()"></label>
            <label>选择 CSV<input type="file" accept=".csv,text/csv" @change="selectedFile = $event.target.files?.[0] || null"></label>
            <template v-if="form.kind==='authorized'"><label>授权说明<textarea v-model="form.rightsNote" required maxlength="500" rows="3" placeholder="说明允许保存、检索、收藏和本地展示的范围。不填写联系人或凭证。"></textarea></label><label class="check"><input v-model="form.rightsAccepted" type="checkbox" required>确认数据可在上述范围内用于本项目</label></template>
            <button class="primary" :disabled="importBusy">{{ importBusy ? '正在导入…' : '导入岗位' }}</button>
            <div v-if="importMessage" class="notice positive" role="status">{{ importMessage }}</div><div v-if="importError" class="notice danger" role="alert">{{ importError }}</div>
          </form><aside class="panel import-note"><p class="eyebrow">导入指南</p><h2>先从模板开始</h2><p>UTF-8 CSV · ≤ 2 MiB · ≤ 1,000 条。文件中不要放入简历、联系人或凭证。</p><a href="/jobs-template.csv" download>下载 CSV 空白模板 ↓</a><a href="/jobs-demo.csv" download>下载合成样例 ↓</a><button class="subtle" :disabled="importBusy" @click="seed">一键导入模拟数据</button><p>全职与校招是独立字段。快照不代表实时在招。</p></aside></div>
        </template>
        <template v-else-if="tab === 'saved'">
          <div class="page-title"><p class="eyebrow">岗位 / COLLECTION</p><h1>已存岗位</h1><p>保留收藏时的版本。补录内容与原始 JD 分开保存。</p></div>
          <div v-if="savedError" class="notice danger" role="alert">{{ savedError }}</div>
          <div v-if="savedLoading" class="blank panel" role="status">正在读取收藏…</div>
          <div v-else-if="!saved.length && !savedError" class="blank panel"><h2>还没有收藏</h2><p>可从任何查到的岗位保存一份可追溯记录。</p><button class="subtle" @click="show('search')">前往岗位搜索</button></div>
          <div class="saved-list">
            <article v-for="item in saved" :key="item.id" class="panel saved-item">
              <div class="job-head"><div><small>{{ item.job.kind==='simulated' ? '模拟数据' : '授权数据' }} · {{ item.job.sourceKey }} · {{ item.job.snapshotOn }}</small><h3>{{ item.job.row.title }}</h3><p>{{ item.job.row.company }} · {{ item.job.row.city || '城市未知' }}</p></div><span class="badge" :class="item.hasAnalyzableJd ? 'success' : 'warning'">{{ item.hasAnalyzableJd ? 'JD 可分析' : '待补 JD' }}</span></div>
              <div class="jd-read"><div><strong>原始职责</strong><p>{{ item.job.row.responsibilities || '未提供' }}</p></div><div><strong>原始任职要求</strong><p>{{ item.job.row.requirements || '未提供' }}</p></div><div v-if="item.userResponsibilities"><strong>用户补充职责</strong><p>{{ item.userResponsibilities }}</p></div><div v-if="item.userRequirements"><strong>用户补充任职要求</strong><p>{{ item.userRequirements }}</p></div></div>
              <form v-if="editor?.id===item.id" class="form edit" @submit.prevent="saveJd"><label>用户补充职责<textarea v-model="editor.responsibilities" maxlength="8000" rows="2"></textarea></label><label>用户补充任职要求<textarea v-model="editor.requirements" maxlength="8000" rows="2"></textarea></label><small>清空输入并保存，可删除补录内容；不会修改原始 JD。</small><div class="actions"><button class="primary" :disabled="collectionBusy">保存 JD 补录</button><button class="subtle" type="button" :disabled="updateBusy" @click="editor=null">取消</button></div></form>
              <div v-else class="actions">
                <button class="primary" type="button" :disabled="collectionBusy || !item.hasAnalyzableJd" @click="show('workbench', item)">打开求职工作台</button>
                <button class="subtle" type="button" :disabled="collectionBusy" @click="openEditor(item)">补充 JD</button>
                <button class="subtle" type="button" :disabled="collectionBusy" @click="unsave(item)">{{ removing === item.id ? '正在取消…' : '取消收藏' }}</button>
              </div>
            </article>
          </div>
        </template>
        <WorkbenchPage v-else-if="tab === 'workbench'" :request="request" :target="workbenchTarget" :initial-interview="initialInterview" @resume="show('resume')" @saved="show('saved')" />
        <KeepAlive><ResumePage v-if="tab === 'resume'" :request="request" /></KeepAlive>
        <footer>职迹 · 个人求职辅助平台 <span>授权文件检索 · 不请求外部招聘数据</span></footer>
      </div>
    </main>
  </div>
</template>

<style scoped>
.brand{align-items:flex-start;flex-direction:column;gap:6px;padding-bottom:48px}
.brand-wordmark{display:block;width:116px;height:auto}
.brand .brand-caption{margin-top:0;font-size:11px;letter-spacing:.14em}
@media(max-width:780px){.brand{justify-content:center;padding:0}.brand-wordmark{width:70px}}
</style>
