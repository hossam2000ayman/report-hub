import { createApp } from 'vue'
import { createPinia } from 'pinia'
import PrimeVue from 'primevue/config'
import Aura from '@primeuix/themes/aura'
import 'primeicons/primeicons.css'

import App from './App.vue'
import router from './router'
import { i18n, setLocale } from './i18n'
import { connectSessionEvents } from './router/sessionEvents'
import './assets/main.css'

// Apply the saved language to <html lang/dir> before the first render.
setLocale(i18n.global.locale.value)

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(i18n)
// Styled mode with the Aura preset; components follow <html dir> for RTL (PrimeVue RTL guide).
// No dark mode in 1.0: PrimeVue's default follows the OS setting, which turned inputs dark on a
// light page. Dark mode only applies under a class the app never sets (yet).
app.use(PrimeVue, {
  theme: { preset: Aura, options: { darkModeSelector: '.app-dark' } },
})

connectSessionEvents(router)

app.mount('#app')
