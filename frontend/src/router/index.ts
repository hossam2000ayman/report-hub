import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { authGuard } from './guard'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/sign-in',
      name: 'sign-in',
      component: () => import('@/views/SignInView.vue'),
      meta: { public: true, layout: 'blank' },
    },
    {
      path: '/change-password',
      name: 'change-password',
      component: () => import('@/views/ChangePasswordView.vue'),
      meta: { layout: 'blank' },
    },
    {
      path: '/',
      name: 'home', // S-02 dashboard (spec F5 §4), every signed-in role
      component: () => import('@/views/DashboardView.vue'),
    },
    {
      path: '/users',
      name: 'users',
      component: () => import('@/views/UsersView.vue'),
      meta: { roles: ['ADMIN'] }, // spec F1 §5: ADMIN only (the server checks too)
    },
    {
      path: '/upload',
      name: 'upload',
      component: () => import('@/views/UploadView.vue'),
      meta: { roles: ['UPLOADER', 'ADMIN'] }, // US-06; the server checks too (BR-05)
    },
    {
      path: '/templates',
      name: 'templates',
      component: () => import('@/views/TemplatesView.vue'),
    },
    {
      path: '/templates/new',
      name: 'template-new',
      component: () => import('@/views/TemplateEditorView.vue'),
      meta: { roles: ['ADMIN'] },
    },
    {
      path: '/templates/:id(\\d+)/edit',
      name: 'template-edit',
      component: () => import('@/views/TemplateEditorView.vue'),
      meta: { roles: ['ADMIN'] },
    },
    {
      path: '/reports',
      name: 'reports',
      component: () => import('@/views/ReportsView.vue'), // every role (spec F6 §4)
    },
    {
      path: '/thresholds',
      name: 'thresholds',
      component: () => import('@/views/ThresholdsView.vue'), // every role reads; admins edit (F7)
    },
    {
      path: '/sites',
      name: 'sites',
      component: () => import('@/views/SitesView.vue'),
      meta: { roles: ['ADMIN'] },
    },
    {
      path: '/settings/company',
      name: 'company-settings',
      component: () => import('@/views/CompanySettingsView.vue'),
      meta: { roles: ['ADMIN'] },
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/views/NotFoundView.vue'),
    },
  ],
})

router.beforeEach((to) => authGuard(to, useAuthStore()))

export default router
