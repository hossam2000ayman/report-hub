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
      { path: '/templates', name: 'templates', component: stub },
      { path: '/reports', name: 'reports', component: stub },
      { path: '/templates/new', name: 'template-new', component: stub },
      { path: '/templates/:id/edit', name: 'template-edit', component: stub },
    ],
  })
}

export function freshPinia() {
  const pinia = createPinia()
  setActivePinia(pinia)
  return pinia
}

export function mountWith(
  component: Component,
  router: Router = testRouter(),
  options: { props?: Record<string, unknown> } = {},
) {
  const pinia = freshPinia()
  const wrapper = mount(component, {
    props: options.props,
    global: {
      plugins: [pinia, router, i18n, [PrimeVue, { theme: 'none' }]],
      // Dialogs teleport to <body>; render them in place so the wrapper can find their content.
      stubs: { teleport: true },
    },
  })
  return { wrapper, router, pinia }
}

export const SITES = [
  { id: 1, code: 'WH-01', nameEn: 'Warehouse 01', nameAr: 'مستودع 01', active: true },
  { id: 2, code: 'WH-02', nameEn: 'Warehouse 02', nameAr: 'مستودع 02', active: true },
  { id: 9, code: 'WH-09', nameEn: 'Warehouse 09', nameAr: 'مستودع 09', active: false },
]

export const ADMIN_ME = { ...ME, id: 100, displayName: 'Boss', role: 'ADMIN', siteIds: [] }

export function userRow(overrides: Record<string, unknown> = {}) {
  return {
    id: 7,
    email: 'omar@acme.test',
    displayName: 'Omar',
    role: 'UPLOADER',
    active: true,
    siteIds: [1, 2],
    createdAt: '2026-12-01T08:00:00Z',
    ...overrides,
  }
}
