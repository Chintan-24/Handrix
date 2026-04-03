<template>
  <div class="container">
    <h2>Converter</h2>

    <!-- Card 1 -->
    <div class="card">
      <h3>Download converter.jar</h3>
      <button @click="download('converter.jar')">Download</button>
    </div>

    <!-- Card 2 -->
    <div class="card">
      <h3>Property Files</h3>
      <ul>
        <li v-for="file in props" :key="file">
          <a @click="download(file)">{{ file }}</a>
        </li>
      </ul>
    </div>

    <!-- Card 3 -->
    <div class="card">
      <h3>Logs</h3>
      <ul>
        <li v-for="log in logs" :key="log">
          <a @click="download(log)">{{ log }}</a>
        </li>
      </ul>
    </div>
  </div>
</template>

<script setup>
const props = ['app.props1', 'app.props2', 'app.props3']
const logs = ['log1.log', 'log2.log', 'log3.log', 'log4.log', 'log5.log']

const download = (file) => {
  window.open(`/api/download/${file}`)
}
</script>