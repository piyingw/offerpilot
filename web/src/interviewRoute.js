const positiveId = x => Number.isSafeInteger(x) && x>0

export function interviewFromHash(raw){
  const match=/^#interview\/([1-9]\d*)\/([1-9]\d*)$/.exec(raw)
  if(!match)return null
  const [workbenchId,sessionId]=match.slice(1).map(Number)
  return positiveId(workbenchId)&&positiveId(sessionId)?{workbenchId,sessionId}:null
}

export function interviewHash(workbenchId,sessionId){
  return positiveId(workbenchId)&&positiveId(sessionId)?`#interview/${workbenchId}/${sessionId}`:''
}

export function clearInterviewHash(){
  if(interviewFromHash(window.location.hash))history.replaceState(null,'',window.location.pathname+window.location.search)
}
