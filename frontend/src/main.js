import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
// Design tokens must load before any screen stylesheet: auth.css and the view
// styles reference ~100 `var(--…)` names and declare none of them, so without
// this import every colour, radius and font falls back to the browser default.
// tokens.css only writes `:root`, so importing it does not restyle the shell.
import './assets/styles/tokens.css'
import './assets/styles/main.css'
const app = createApp(App)
app.use(createPinia())
app.use(router)
app.mount('#app')
