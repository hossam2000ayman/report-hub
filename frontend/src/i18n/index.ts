import { createI18n } from 'vue-i18n'
import en from './en.json'
import ar from './ar.json'

export type Locale = 'en' | 'ar'
type MessageSchema = typeof en

const STORAGE_KEY = 'reporthub.locale'

function savedLocale(): Locale {
  return localStorage.getItem(STORAGE_KEY) === 'ar' ? 'ar' : 'en'
}

export const i18n = createI18n<[MessageSchema], Locale, false>({
  legacy: false,
  locale: savedLocale(),
  fallbackLocale: 'en',
  messages: { en, ar },
})

/** Changes the language and the page direction together, so Arabic is always right-to-left. */
export function setLocale(locale: Locale): void {
  i18n.global.locale.value = locale
  document.documentElement.lang = locale
  document.documentElement.dir = locale === 'ar' ? 'rtl' : 'ltr'
  localStorage.setItem(STORAGE_KEY, locale)
}
