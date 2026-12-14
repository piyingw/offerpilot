export function progressDigest(plans,applications,today){
  return {unfinished:plans.filter(t=>t.status!=='done').length,applications:applications.length,
    due:applications.filter(a=>!['closed','rejected'].includes(a.stage)&&a.followUpOn&&a.followUpOn<=today).length}
}
