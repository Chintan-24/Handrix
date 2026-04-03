<template>
  <div class="container">
    <h2>Welcome</h2>

    <select v-model="client">
      <option disabled value="">Choose Client</option>
      <option>EMN</option>
    </select>

    <button @click="goNext">Update</button>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'

const client = ref('')
const router = useRouter()

const goNext = () => {
  if (client.value) {
    router.push('/apps')
  } else {
    alert('Please select client')
  }
}
</script>