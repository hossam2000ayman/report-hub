/**
 * Spec F5 D-7 and F6: Latin digits in both languages, at most 2 decimals, trailing zeros dropped,
 * thousands separator. The PDF uses the same rule, so the two show the same text.
 */
const FORMATS = {
  en: new Intl.NumberFormat('en-GB', { maximumFractionDigits: 2 }),
  ar: new Intl.NumberFormat('ar-EG-u-nu-latn', { maximumFractionDigits: 2 }),
}

export function formatNumber(value: number, locale: string): string {
  return (locale === 'ar' ? FORMATS.ar : FORMATS.en).format(value)
}

/** Value and unit, e.g. "22.5 °C". Show it inside `dir="ltr"` so Arabic text can't flip it. */
export function formatValue(value: number, unit: string | null | undefined, locale: string) {
  const number = formatNumber(value, locale)
  return unit ? `${number} ${unit}` : number
}
