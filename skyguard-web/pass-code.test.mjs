import test from 'node:test'
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {codeFormat,encodeAztecMatrix} from './pass-code.mjs'
import {normalizePass} from './wallet.mjs'
const ZXing=createRequire(import.meta.url)('./zxing.js')

function read(matrix){
  const scale=5,pad=4*scale,side=matrix.length*scale+2*pad
  const light=new Uint8ClampedArray(side*side).fill(255)
  for(let y=0;y<side-2*pad;y++)for(let x=0;x<side-2*pad;x++)
    if(matrix[Math.floor(y/scale)][Math.floor(x/scale)])light[(y+pad)*side+x+pad]=0
  const bitmap=new ZXing.BinaryBitmap(new ZXing.HybridBinarizer(new ZXing.RGBLuminanceSource(light,side,side)))
  return new ZXing.AztecCodeReader().decode(bitmap).getText()
}

test('Aztec codes read back as the same boarding pass text',()=>{
  const one='M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0023 100'
  for(const text of [one,one+'^'.repeat(1)+'160MM6356BTK 2A2351234567890'.repeat(4),'LOUNGE-123456','https://example.com/a?b=1&c=2'])
    assert.equal(read(encodeAztecMatrix(text,ZXing)),text)
})
test('text that one Aztec code cannot hold is refused so that QR is used',()=>{
  for(const text of ['','A'.repeat(700),'Иванов'])assert.equal(encodeAztecMatrix(text,ZXing),null)
  assert.equal(encodeAztecMatrix('ABC',null),null)
})
test('every spelling of a code format is understood',()=>{
  for(const [name,kind] of [['PKBarcodeFormatAztec','aztec'],['AZTEC','aztec'],['PDF_417','pdf417'],['PKBarcodeFormatPDF417','pdf417'],['qr_code','qr'],['',"qr"],[undefined,'qr']])assert.equal(codeFormat(name),kind)
})
test('a pass keeps the code chosen for it and drops unknown values',()=>{
  const pass={number:'TK414',from:'VKO',to:'IST',raw:'M1',barcodeFormat:'AZTEC'}
  assert.equal(normalizePass({...pass,displayFormat:'pdf417'}).displayFormat,'pdf417')
  assert.equal(normalizePass({...pass,displayFormat:'<b>'}).displayFormat,undefined)
})
