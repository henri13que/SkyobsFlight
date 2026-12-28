import {startViewer} from './agent.mjs'
import {applyWebLang,getWebLang,setWebLang,SUPPORTED_LANGS} from './i18n.mjs'
const qLang=new URLSearchParams(location.search).get('lang')
if(qLang&&(qLang==='cnr'||SUPPORTED_LANGS.includes(qLang)))setWebLang(qLang)
applyWebLang(document,getWebLang())
startViewer(document.getElementById('tracking'))
