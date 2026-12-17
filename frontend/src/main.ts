import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import HubIcon from './components/HubIcon.vue'
import router from './router'
import App from './App.vue'
import './styles/global.css'
import './styles/views.css'
import './styles/macos.css'
import './styles/ai-assistant.css'

const app = createApp(App)
app.use(createPinia())
app.component('HubIcon', HubIcon)
app.use(ElementPlus, { locale: zhCn })
app.use(router)
app.mount('#app')
