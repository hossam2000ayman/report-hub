import { createApp } from 'vue'
import { createPinia } from 'pinia'
import PrimeVue from 'primevue/config'
import Aura from '@primeuix/themes/aura'
import { definePreset } from '@primeuix/themes'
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
// H4 accessibility: Aura's default primary (emerald-500) under white button text is about 2.5:1, below
// WCAG AA's 4.5:1. Emerald-700 is about 5.5:1, for buttons, links and the active menu item alike.
const ReportHubTheme = definePreset(Aura, {
  semantic: {
    colorScheme: {
      light: {
        primary: {
          color: '{primary.700}',
          contrastColor: '#ffffff',
          hoverColor: '{primary.800}',
          activeColor: '{primary.900}',
        },
      },
    },
  },
  // Message text in Aura is the 600 step on a 50 background (amber is ~2.9:1); the 800 step passes AA.
  components: {
    // unselected options of SelectButton (language, threshold direction): surface.500 on surface.100
    // is ~4.3:1; surface.600 is ~7:1
    togglebutton: {
      colorScheme: {
        light: { root: { color: '{surface.600}' }, icon: { color: '{surface.600}' } },
      },
    },
    message: {
      colorScheme: {
        light: {
          info: { color: '{blue.800}' },
          success: { color: '{green.800}' },
          warn: { color: '{yellow.800}' },
          error: { color: '{red.800}' },
          secondary: { color: '{surface.700}' },
        },
      },
    },
  },
})

app.use(PrimeVue, {
  theme: { preset: ReportHubTheme, options: { darkModeSelector: '.app-dark' } },
})

connectSessionEvents(router)

app.mount('#app')
