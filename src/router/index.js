import Vue from 'vue'
import VueRouter from 'vue-router'
import HomeView from '../views/HomeView.vue'

Vue.use(VueRouter)

const router = new VueRouter({
  mode: 'hash',
  base: import.meta.env.BASE_URL,
  routes: [
    {
      path: '/',
      name: 'home',
      component: HomeView
    },
    {
      path: '/plugin-test',
      name: 'plugin-test',
      component: () => import('../views/PluginTestView.vue')
    },
    {
      path: '/python',
      name: 'python-playground',
      component: () => import('../views/PythonPlayground.vue')
    },
    {
      path: '/terminal',
      name: 'terminal-playground',
      component: () => import('../views/TerminalPlayground.vue')
    },
    {
      path: '/xterm',
      name: 'xterm-playground',
      component: () => import('../views/XtermPlayground.vue')
    },
    {
      path: '/automation',
      name: 'automation-playground',
      component: () => import('../views/AutomationPlayground.vue')
    },
    {
      path: '/local-server',
      name: 'local-server-playground',
      component: () => import('../views/LocalServerPlayground.vue')
    },
    {
      path: '/about',
      name: 'about',
      // route level code-splitting
      // this generates a separate chunk (About.[hash].js) for this route
      // which is lazy-loaded when the route is visited.
      component: () => import('../views/AboutView.vue')
    }
  ]
})

export default router
