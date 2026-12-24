import {startViewer} from './agent.mjs'
import {applyWebLang,getWebLang} from './i18n.mjs'
applyWebLang(document,getWebLang())
startViewer(document.getElementById('tracking'))
