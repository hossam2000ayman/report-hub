/**
 * jsdom (the test browser) has no matchMedia; PrimeVue's Dialog uses it for responsive
 * breakpoints. Tests run at a desktop size, so no media query ever matches.
 */
if (!window.matchMedia) {
  window.matchMedia = (query: string): MediaQueryList => ({
    matches: false,
    media: query,
    onchange: null,
    addEventListener: () => {},
    removeEventListener: () => {},
    addListener: () => {},
    removeListener: () => {},
    dispatchEvent: () => false,
  })
}

// The demo banner info is asked once per page load (api/demo.ts); each test is a new "page".
import { afterEach } from 'vitest'
import { forgetDemoInfo } from '@/api/demo'
afterEach(() => forgetDemoInfo())
