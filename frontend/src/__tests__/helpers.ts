import { vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import PrimeVue from 'primevue/config'
import type { Component } from 'vue'
import { i18n } from '@/i18n'

/** A fake server: one function decides the answer for each request (method + path). */
export type Handler = (request: Request, path: string) => Response | Promise<Response>

export function stubServer(handler: Handler) {
  const calls: Request[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: Request | string) => {
      const request =
        typeof input === 'string' ? new Request(new URL(input, location.origin)) : input
      calls.push(request)
      return handler(request, new URL(request.url).pathname)
    }),
  )
  return calls
}

export function json(status: number, body: unknown, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json',
      ...headers,
    },
  })
}

export function problem(status: number, code: string, extra: Record<string, unknown> = {}) {
  return json(status, { type: 'about:blank', title: code, status, code, ...extra })
}

export const ME = {
  id: 1,
  email: 'sara@acme.test',
  displayName: 'Sara',
  role: 'UPLOADER',
  mustChangePassword: false,
  siteIds: [3],
} as const

/** A router with the real route names; views are tiny stubs unless the test mounts one. */
export function testRouter(): Router {
  const stub = { template: '<div />' }
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/sign-in', name: 'sign-in', component: stub, meta: { public: true } },
      { path: '/change-password', name: 'change-password', component: stub },
      { path: '/', name: 'home', component: stub },
      { path: '/users', name: 'users', component: stub, meta: { roles: ['ADMIN'] } },
    ],
  })
}

export function freshPinia() {
  const pinia = createPinia()
  setActivePinia(pinia)
  return pinia
}

export function mountWith(component: Component, router: Router = testRouter()) {
  const pinia = freshPinia()
  const wrapper = mount(component, {
    global: { plugins: [pinia, router, i18n, [PrimeVue, { theme: 'none' }]] },
  })
  return { wrapper, router, pinia }
}
