import { createApp } from 'vue'

async function launch() {
  if (import.meta.env.VITE_ACCOUNT_MODE === 'true') {
    const { default: AccountApp } = await import('./AccountApp.vue')
    document.title = '个人空间 · OfferPilot'
    createApp(AccountApp).mount('#app')
  } else {
    const [{ default: App }] = await Promise.all([import('./App.vue'), import('./style.css')])
    createApp(App).mount('#app')
  }
}

launch()
