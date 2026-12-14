export const sections = [
  ['overview','求职总览','查看资料和下一步'], ['jobs','岗位库','查找岗位，管理收藏'],
  ['resume','我的简历','导入、编辑和保存版本'], ['match','岗位匹配','对照岗位要求与简历证据'],
  ['materials','求职材料','准备岗位专属材料'], ['interviews','模拟面试','选岗、练习与复盘'],
  ['growth','成长与进度','管理技能任务和真实投递'],
]
export function routeOf(hash){
  if(['#growth/plans','#growth/applications'].includes(hash))return 'growth'
  if(hash==='#jobs/saved')return 'jobs'
  if(/^#interviews\/[1-9]\d*$/.test(hash))return 'interviews'
  const key=hash.slice(1)
  return key==='account'||sections.some(([id])=>id===key)?key:'overview'
}
export function nextStep(latest,saved,sessions){
  const active=sessions.find(s=>s.state!=='finished'), review=sessions.find(s=>s.reviewState==='awaiting_confirmation')
  if(active)return {href:'#interviews/'+active.id,title:'继续上次的模拟面试',detail:active.jobTitle}
  if(review)return {href:'#interviews/'+review.id,title:'确认面试复盘',detail:review.jobTitle}
  if(!latest)return {href:'#resume',title:'创建第一份简历',detail:'从模板开始，或导入已有的 Markdown 简历。'}
  if(!saved.length)return {href:'#jobs',title:'挑选感兴趣的岗位',detail:'把想继续了解的岗位加入收藏。'}
  return {href:'#interviews',title:'开始一场模拟面试',detail:'选择目标岗位，使用自己的简历练习。'}
}
