<template>
  <div class="container">
    <h2>Select Application</h2>

    <button @click="goConverter">Converter</button>
    <button @click="goNod">NOD App</button>
  </div>
</template>


<script setup>
import { useRouter } from 'vue-router'

const router = useRouter()

const goConverter = () => router.push('/converter')
const goNod = () => router.push('/nod')
</script>