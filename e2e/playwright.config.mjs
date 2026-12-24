import {defineConfig,devices} from '@playwright/test'

const port=4199
export default defineConfig({
  testDir:'.',
  forbidOnly:!!process.env.CI,
  reporter:process.env.CI?[['list'],['html',{open:'never'}]]:'list',
  use:{baseURL:'http://127.0.0.1:'+port,locale:'ru-RU',timezoneId:'Europe/Moscow',colorScheme:'light',screenshot:'only-on-failure'},
  projects:[{name:'phone',use:{...devices['Pixel 7'],locale:'ru-RU',timezoneId:'Europe/Moscow'}}],
  webServer:{command:'node ../skyguard-web/server.mjs',url:'http://127.0.0.1:'+port,env:{PORT:String(port)}},
})
