import test from 'node:test'
import assert from 'node:assert/strict'
import {readDocument, readableText} from './document-reader.mjs'
import {extractPdfTextBestEffort} from './pass-enrich.mjs'
test('PDF bytes are never parsed as a booking',async()=>{
  assert.equal(await extractPdfTextBestEffort(new TextEncoder().encode('%PDF-1.4\nstream\n(FAKE_BINARY_DATA)\nendstream')),'')
  assert.equal(readableText('\x00\x00\ufffd\ufffd'),'')
  await assert.rejects(()=>readDocument({byteLength:17000000}),/size/)
})
