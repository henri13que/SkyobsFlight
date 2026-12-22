import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'
import {exportCsv,readJournal,reconcile} from './journal.mjs'
const ports=JSON.parse(readFileSync(new URL('./catalog.json',import.meta.url))).airports
const {rows}=readJournal(readFileSync(0,'utf8'),ports,'2026-12-19')
assert.equal(rows.length,4)
assert.equal(rows.filter(r=>r.future).length,1)
for(const period of [true,false])assert.equal(reconcile(rows,rows,period,'fill').updated,0)
process.stdout.write(exportCsv(rows))
