<script setup>
import api from '../services/api'

api.get('/hello')
  .then(res => console.log(res.data))
  .catch(err => console.log(err))
</script>