import {parseResumeTokens,renderResumeInline,renderResumeTokens} from './resumeMarkdown.js'

// The visual editor never round-trips the full file through generated HTML.
// Each supported block receives a source span; other blocks stay untouched.
const EOL=/\r\n|\n|\r/g
const inlineText=new Set(['text','text_special','code_inline','softbreak','hardbreak'])
const inlineStyle=new Set(['strong_open','strong_close','em_open','em_close','s_open','s_close'])
const marker=/^( {0,3})([-+*]|\d{1,9}[.)])( {1,4})(?=\S)/

function sourceLines(source){
  const lines=[];let start=0
  for(const m of source.matchAll(EOL)){
    const end=m.index+m[0].length
    lines.push({start,stop:m.index,end,text:source.slice(start,m.index),eol:m[0]});start=end
  }
  lines.push({start,stop:source.length,end:source.length,text:source.slice(start),eol:''})
  return lines
}
function closing(tokens,i){
  const t=tokens[i]
  if(t.nesting!==1)return i
  const endType=t.type.replace(/_open$/,'_close')
  for(let j=i+1;j<tokens.length;j++)if(tokens[j].type===endType&&tokens[j].level===t.level)return j
  return i
}
function plainInline(tokens){
  return tokens.map(t=>t.type==='softbreak'||t.type==='hardbreak'?'\n':inlineText.has(t.type)?t.content:'').join('')
}
function fieldFor(lines,container,inline,kind){
  if(!inline?.children?.length||!container.map||inline.children.some(t=>!inlineText.has(t.type)&&!inlineStyle.has(t.type)))return null
  const [line,after]=container.map
  const first=lines[line], last=lines[after-1]
  if(!first||!last)return null
  const bom=first.start===0&&first.text.startsWith('\uFEFF')?1:0
  const raw=first.text.slice(bom)
  const listPrefix=kind==='item'?raw.match(marker):null
  if(kind==='item'&&!listPrefix)return null
  let prefix=listPrefix?.[0]??raw.match(/^ {0,3}/)[0]
  let stop=last.stop
  if(kind==='heading'){
    const atx=raw.match(/^ {0,3}#{1,6}(?:[ \t]+|$)/)
    if(atx){
      prefix=atx[0]
      const suffix=raw.slice(prefix.length).match(/[ \t]+#+[ \t]*$/)?.[0]||''
      stop-=suffix.length
    }else if(after-line===2) stop=first.stop // leave the Setext underline untouched
    else return null
  }
  const plain=plainInline(inline.children)
  if(!plain.trim())return null
  return {key:`${kind}-${line}`,kind,plain,start:first.start+bom+prefix.length,stop,
    lineStart:first.start+bom,lineEnd:last.end,
    eol:first.eol||lines.find(l=>l.eol)?.eol||'\n',
    continuation:kind==='item'?' '.repeat(prefix.length):prefix,
    formatted:inline.children.some(t=>inlineStyle.has(t.type)||t.type==='code_inline'||t.type==='hardbreak')}
}

export function visualResume(source){
  const env={},tokens=parseResumeTokens(source,env),lines=sourceLines(source)
  const blocks=[]
  for(let i=0;i<tokens.length;){
    const t=tokens[i], end=closing(tokens,i), block=tokens.slice(i,end+1), key=`${t.type}-${i}`
    if(t.type==='heading_open'||t.type==='paragraph_open'){
      const kind=t.type==='heading_open'?'heading':'paragraph', inline=block[1]
      const field=fieldFor(lines,t,inline,kind)
      if(field){
        const following=tokens[end+1]
        const emptySection=kind==='heading'&&t.tag!=='h1'&&(!following||following.type==='heading_open')
        const anchor=emptySection?{offset:lines[t.map[1]-1].stop,eol:field.eol,indent:'',marker:'-',newList:true}:null
        blocks.push({key,kind,tag:t.tag,field,anchor,html:renderResumeInline(inline.children,env)})
        i=end+1;continue
      }
    }
    if(t.type==='bullet_list_open'||t.type==='ordered_list_open'){
      const items=[]
      let supported=end>i
      let lastMarker,lastLine
      for(let j=i+1;j<end&&supported;){
        const item=tokens[j], itemEnd=closing(tokens,j), para=tokens[j+1], inline=tokens[j+2]
        // Only a single paragraph per list item. Do not flatten nested lists or fenced content.
        if(item.type!=='list_item_open'||itemEnd!==j+4||para?.type!=='paragraph_open'||inline?.type!=='inline'||!para.map){supported=false;break}
        lastMarker=lines[para.map[0]].text.replace(/^\uFEFF/,'').match(marker)
        lastLine=lines[para.map[1]-1]
        if(!lastMarker||!lastLine){supported=false;break}
        items.push({key:`item-${j}`,field:fieldFor(lines,para,inline,'item'),html:renderResumeInline(inline.children,env)})
        j=itemEnd+1
      }
      if(supported&&items.length){
        const mark=lastMarker[2]
        const next=t.tag==='ol'?`${Math.min(999999999,Number(mark.slice(0,-1))+1)}${mark.at(-1)}`:mark
        blocks.push({key,kind:'list',tag:t.tag,start:t.attrGet('start')||null,items,
          anchor:{offset:lastLine.stop,eol:lastLine.eol||lines.find(l=>l.eol)?.eol||'\n',indent:lastMarker[1],marker:next}})
        i=end+1;continue
      }
    }
    blocks.push({key,kind:'readonly',html:renderResumeTokens(block,env)})
    i=end+1
  }
  return blocks
}

function escapeLine(text){
  return text.replace(/[\\`*_\[\]<>#&|~]/g,'\\$&')
    .replace(/^([+-])(?=\s|$)/,'\\$1').replace(/^(\d+)([.)])(?=\s|$)/,'$1\\$2').replace(/^(=+|(?:-[ \t]*){2,}-?)[ \t]*$/,'\\$1')
}
function clean(value){
  // Blank lines would create new blocks. Use the add-entry action for separate items.
  return value.replace(/\0/g,'').split(/\r\n|\n|\r/).map(line=>line.trim()).filter(Boolean)
}
export function replaceResumeField(source,field,value){
  if(value===field.plain)return source
  const lines=clean(value)
  if(!lines.length)return source // deleting a list item is deliberate and separate
  const body=field.kind==='heading'?escapeLine(lines.join(' ')):lines.map(escapeLine).join(field.eol+field.continuation)
  return source.slice(0,field.start)+body+source.slice(field.stop)
}
export function insertResumeItem(source,anchor,value){
  const lines=clean(value)
  if(!lines.length)return source
  const prefix=anchor.indent+anchor.marker+' '
  const separation=anchor.newList?anchor.eol.repeat(2):anchor.eol
  return source.slice(0,anchor.offset)+separation+prefix+lines.map(escapeLine).join(anchor.eol+' '.repeat(prefix.length))+source.slice(anchor.offset)
}
export function removeResumeItem(source,field){
  if(field.kind!=='item')return source
  return source.slice(0,field.lineStart)+source.slice(field.lineEnd)
}
