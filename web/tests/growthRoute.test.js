import test from 'node:test'
import assert from 'node:assert/strict'
import {routeOf} from '../src/workspace.js'
test('growth links keep applications and skills inside the account workspace',()=>{
 for(const h of ['#growth','#growth/plans','#growth/applications']) assert.equal(routeOf(h),'growth')
 assert.equal(routeOf('#growth/unknown'),'overview')
})
