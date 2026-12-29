import base from './playwright.config.mjs'
export default {...base,testMatch:'**/visual-matrix.mjs',workers:1}
