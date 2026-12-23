// Lightweight RU/EN i18n helper for SkyObs Web (localStorage persisted, zero dependencies).
import { formatBaggageRu } from './baggage.mjs'

export const LANG_STORAGE_KEY = 'skyobs.lang.v1'

export function getWebLang() {
  try {
    const v = localStorage.getItem(LANG_STORAGE_KEY)
    return v === 'en' ? 'en' : 'ru'
  } catch {
    return 'ru'
  }
}

export function setWebLang(lang) {
  const next = lang === 'en' ? 'en' : 'ru'
  try { localStorage.setItem(LANG_STORAGE_KEY, next) } catch {}
  return next
}

export function tr(ru, en, lang = getWebLang()) {
  return lang === 'en' ? en : ru
}

export function formatBaggageI18n(raw, lang = getWebLang()) {
  if (lang !== 'en') return formatBaggageRu(raw)
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean) return 'Not listed on pass'
  if (clean === 'NIL' || clean === 'NO' || clean === 'NON' || clean === 'NONE' || clean === '0' || clean === '00') {
    return 'No checked bag'
  }
  const mult = /^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$/.exec(clean)
  if (mult) {
    const count = Number(mult[1])
    const amount = Number(mult[2])
    const unit = mult[3]
    if (count === 0 || amount === 0) return 'No checked bag'
    if (unit === 'K' || unit === 'KG' || unit === 'КГ') return `${count} × ${amount} kg (${count * amount} kg)`
    if (unit === 'L' || unit === 'LB' || unit === 'LBS') return `${count} × ${amount} lb (≈ ${Math.round(amount * 0.453592)} kg)`
    const total = count * amount
    return total === 1 ? '1 piece' : `${total} pieces`
  }
  const kg = /^(\d{1,2})\s*(?:K|KG|КГ)$/.exec(clean)
  if (kg) return Number(kg[1]) === 0 ? 'No checked bag' : `${Number(kg[1])} kg`
  const lb = /^(\d{1,2})\s*(?:L|LB|LBS)$/.exec(clean)
  if (lb) {
    const n = Number(lb[1])
    return n === 0 ? 'No checked bag' : `${n} lb (≈ ${Math.round(n * 0.453592)} kg)`
  }
  const pc = /^(\d{1,2})\s*(?:PC|P)$/.exec(clean)
  if (pc) {
    const n = Number(pc[1])
    return n === 0 ? 'No checked bag' : (n === 1 ? '1 piece' : `${n} pieces`)
  }
  return String(raw).trim()
}
