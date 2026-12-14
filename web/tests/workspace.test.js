import test from 'node:test'
import assert from 'node:assert/strict'
import {routeOf,nextStep,sections} from '../src/workspace.js'
test('seven independent destinations and protected deep links',()=>{assert.equal(sections.length,7); for(const [key] of sections)assert.equal(routeOf('#'+key),key);assert.equal(routeOf('#interviews/5'),'interviews');assert.equal(routeOf('#account'),'account');assert.equal(routeOf('#interviews/no'),'overview')})
test('overview recommends real work rather than a fabricated session',()=>{assert.equal(nextStep(null,[],[]).href,'#resume');assert.equal(nextStep(2,[],[]).href,'#jobs');assert.equal(nextStep(2,[{}],[]).href,'#interviews');assert.equal(nextStep(2,[],[{id:4,state:'finished'},{id:3,state:'awaiting_answer'}]).href,'#interviews/3');assert.equal(nextStep(2,[],[{id:4,state:'finished',reviewState:'awaiting_confirmation'}]).href,'#interviews/4')})
