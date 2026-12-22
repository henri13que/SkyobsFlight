import test from 'node:test'
import assert from 'node:assert/strict'
import { parseMrz, verifyDocumentAgainstPass, checkVisaRequirement } from './mrz.mjs'

function cd(str) {
  const w = [7, 3, 1]
  let sum = 0
  for (let i = 0; i < str.length; i++) {
    const ch = str[i]
    const v = ch === '<' ? 0 : (ch >= '0' && ch <= '9' ? ch.charCodeAt(0) - 48 : ch.charCodeAt(0) - 55)
    sum += v * w[i % 3]
  }
  return String(sum % 10)
}

function makeTd3(issuer, nat, family, given, num, dob, exp) {
  const line1 = (`P<${issuer}${family}<<${given}`).padEnd(44, '<')
  const num9 = num.padEnd(9, '<')
  const line2 = (`${num9}${cd(num9)}${nat}${dob}${cd(dob)}M${exp}${cd(exp)}`).padEnd(44, '<')
  return `${line1}\n${line2}`
}

test('parseMrz parses valid TD3 passport and rejects bad check digit', () => {
  const raw = makeTd3('RUS', 'RUS', 'IVANOV', 'IVAN', '751234567', '900515', '320515')
  const doc = parseMrz(raw, new Date('2026-12-22T00:00:00Z'))
  assert.ok(doc)
  assert.equal(doc.format, 'TD3')
  assert.equal(doc.family, 'IVANOV')
  assert.equal(doc.given, 'IVAN')
  assert.equal(doc.number, '751234567')
  assert.equal(doc.nationalityIso2, 'RU')
  assert.equal(doc.expiryDate, '2032-05-15')

  const bad = raw.slice(0, -1).replace(/(\d)(?=[A-Z]{3}900515)/, '9')
  assert.equal(parseMrz(bad), null)
})

test('verifyDocumentAgainstPass checks name match, expiry window, and visa rules', () => {
  const raw = makeTd3('RUS', 'RUS', 'PETROV', 'ALEXEY', '551122334', '880101', '270301')
  const mrz = parseMrz(raw, new Date('2026-12-22T00:00:00Z'))
  const res = verifyDocumentAgainstPass(mrz, { passenger: 'PETROV/ALEXEY MR', date: '2026-12-25' }, 'TR')
  assert.equal(res.name.status, 'ok')
  assert.equal(res.expiry.status, 'warn')
  assert.equal(res.visa.level, 'ok')
  assert.match(res.visa.caution, /исключительно к прямому въезду/i)
  assert.equal(checkVisaRequirement('RU', 'GB').level, 'warn')
  assert.equal(checkVisaRequirement('RU', 'FR').level, 'warn')
  assert.match(checkVisaRequirement('RU', 'FR').text, /паспорта 10\/5 лет/i)
  assert.equal(checkVisaRequirement('RU', 'RU').caution, '')
  assert.equal(checkVisaRequirement('DE', 'FR').level, 'ok')
  assert.equal(checkVisaRequirement('DE', 'FR').caution, '')
})
