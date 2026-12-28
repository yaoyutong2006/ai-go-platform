
import { createRouter, createWebHistory } from 'vue-router'

import Home from './views/Home.vue'
import Auth from './views/Auth.vue'
import DifficultyView from './views/DifficultyView.vue'
import GameView from './views/GameView.vue'

const router = createRouter({
    history: createWebHistory(),

    routes: [
        {
            path: '/',
            name: 'Home',
            component: Home
        },
        {
            path: '/login',
            name: 'Login',
            component: Auth,
            props: { mode: 'login' }
        },
        {
            path: '/register',
            name: 'Register',
            component: Auth,
            props: { mode: 'register' }
        },
        {
            path: '/difficulty',
            name: 'Difficulty',
            component: DifficultyView
        },
        {
            path: '/game',
            name: 'Game',
            component: GameView
        }
    ]
})

router.beforeEach(to => {
    const token = localStorage.getItem('aigo_token')

    // 未登录用户不能进入需要登录的页面
    if (
        ['/', '/difficulty', '/game'].includes(to.path) &&
        !token
    ) {
        return '/login'
    }

    // 已登录用户不再进入登录和注册页面
    if (
        ['/login', '/register'].includes(to.path) &&
        token
    ) {
        return '/'
    }
})

export default router
