import MarkdownIt from 'markdown-it'

export const resumeLimit=16000
const markdown=new MarkdownIt({html:false, breaks:true, linkify:false})
// The local preview never opens a link, loads a remote picture, or executes raw HTML.
markdown.renderer.rules.link_open=()=>''
markdown.renderer.rules.link_close=()=>''
markdown.renderer.rules.image=(tokens,i)=>`[图片：${markdown.utils.escapeHtml(tokens[i].content)}]`
const renderSource=source=>(source||'').replace(/^\uFEFF/,'')
export const renderResume=source=>markdown.render(renderSource(source))
export const parseResumeTokens=(source,env)=>markdown.parse(renderSource(source),env)
export const renderResumeTokens=(tokens,env)=>markdown.renderer.render(tokens,markdown.options,env)
export const renderResumeInline=(tokens,env)=>markdown.renderer.renderInline(tokens,markdown.options,env)
export const resumeSize=text=>[...text].length

export async function readResumeFile(file){
  if(!/\.(md|markdown)$/i.test(file.name))throw new Error('请选择 .md 或 .markdown 文件。')
  if(file.size>65536)throw new Error('文件超过 64 KiB，请精简后再导入。')
  const bytes=await file.arrayBuffer()
  let text
  try{text=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(bytes)}catch{throw new Error('文件不是有效的 UTF-8 Markdown。')}
  if(!text.trim()||text.includes('\0'))throw new Error('Markdown 正文为空或含无效字符。')
  if(resumeSize(text)>resumeLimit)throw new Error('简历正文不能超过 16,000 个字符。')
  return text
}

const fields={
  教育背景:'**学校 · 专业 · 学历**｜起止时间\n\n- 选填：相关课程、奖项或毕业设计。',
  专业技能:'- 用技术名称配上使用场景，例如：在哪个项目用 Spring Boot 开发了哪些接口。',
  项目经历:'### 项目名称｜你的角色\n\n- 背景：项目解决什么问题？\n- 行动：你具体做了什么，使用了什么技术？\n- 结果：写实际结果，没有可靠数据时不用编百分比。',
  实习经历:'### 公司 / 团队｜岗位｜起止时间\n\n- 写清你的职责、自己的行动以及可核对的成果。没有实习经历可以删除本节。',
}
const template=(id,name,summary,sections)=>({id,name,summary,body:'# 姓名\n求职方向 · 城市 · 联系方式（选填）\n\n'+sections.map(x=>`## ${x}\n\n${fields[x]}`).join('\n\n')+'\n'})
export const resumeTemplates=[
  template('campus','校招通用','单栏 · 起步模板教育优先',['教育背景','专业技能','项目经历','实习经历']),
  template('tech','研发项目','技术分区 · 起步模板项目优先',['项目经历','专业技能','实习经历','教育背景']),
  template('intern','实习经历','时间轴风格 · 起步模板经历优先',['实习经历','项目经历','专业技能','教育背景']),
]
