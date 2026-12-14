import test from 'node:test'
import assert from 'node:assert/strict'
import {interviewFromHash, interviewHash} from '../src/interviewRoute.js'

test('a bookmarked interview location preserves the workbench and session IDs',()=>{
  assert.equal(interviewHash(12,41),'#interview/12/41')
  assert.deepEqual(interviewFromHash('#interview/12/41'),{workbenchId:12,sessionId:41})
})
test('partial, ambiguous and unsafe interview pointers are ignored',()=>{
  for(const h of ['', '#interview/2', '#interview/0/3', '#interview/2/03', '#interview/1/3/9', '#interview/1/9007199254740993'])assert.equal(interviewFromHash(h),null)
  assert.equal(interviewHash(2,-3),'')
})
