import test from 'node:test'
import assert from 'node:assert/strict'
import {progressDigest} from '../src/progressDigest.js'
test('pending follow-ups exclude closed applications and finished learning tasks',()=>{
 const d=progressDigest([{status:'done'},{status:'doing'}],[{stage:'rejected',followUpOn:'2026-12-01'},{stage:'applied',followUpOn:'2026-12-13'},{stage:'interview',followUpOn:'2026-12-15'},{stage:'closed',followUpOn:null}],'2026-12-13');assert.deepEqual(d,{unfinished:1,applications:4,due:1})
})
