import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router'
import { i18n, setLocale } from './i18n'
import './assets/main.css'

// Apply the saved language to <html lang/dir> before the first render.
setLocale(i18n.global.locale.value)

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(i18n)

app.mount('#app')
