import { createRouter, createWebHistory } from 'vue-router'
import Welcome from '../views/Welcome.vue'
import AppSelection from '../views/AppSelection.vue'
import Converter from '../views/Converter.vue'
import NodApp from '../views/NodApp.vue'

const routes = [
  { path: '/', component: Welcome },
  { path: '/apps', component: AppSelection },
  { path: '/converter', component: Converter },
  { path: '/nod', component: NodApp }
]

export default createRouter({
  history: createWebHistory(),
  routes
})