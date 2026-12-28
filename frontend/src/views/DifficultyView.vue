
<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'

const router = useRouter()

const difficulty = ref('medium')
const boardSize = ref(19)
const color = ref('black')

function startGame() {
  router.push({
    path: '/game',
    query: {
      difficulty: difficulty.value,
      boardSize: String(boardSize.value),
      color: color.value
    }
  })
}
</script>

<template>
  <main class="page">
    <section class="panel">
      <div class="brand">AI GO · 智弈</div>

      <h1>选择你的 AI 对手</h1>
      <p class="subtitle">选择适合自己的挑战等级，开始一场智慧对决。</p>

      <h3>AI 难度</h3>
      <div class="options">
        <button
            v-for="item in [
            { value: 'easy', name: '简单', desc: '轻松入门' },
            { value: 'medium', name: '中等', desc: '策略挑战' },
            { value: 'hard', name: '困难', desc: '高强度对弈' }
          ]"
            :key="item.value"
            :class="{ active: difficulty === item.value }"
            @click="difficulty = item.value"
        >
          <strong>{{ item.name }}</strong>
          <span>{{ item.desc }}</span>
        </button>
      </div>

      <h3>棋盘规格</h3>
      <div class="options sizes">
        <button
            v-for="size in [9, 13, 19]"
            :key="size"
            :class="{ active: boardSize === size }"
            @click="boardSize = size"
        >
          {{ size }} 路
        </button>
      </div>

      <h3>执棋颜色</h3>
      <div class="options sizes">
        <button
            :class="{ active: color === 'black' }"
            @click="color = 'black'"
        >
          ⚫ 执黑先行
        </button>
        <button
            :class="{ active: color === 'white' }"
            @click="color = 'white'"
        >
          ⚪ 执白后行
        </button>
      </div>

      <button class="start" @click="startGame">
        开始博弈 →
      </button>

      <button class="back" @click="router.push('/')">
        返回首页
      </button>
    </section>
  </main>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: #080f20;
  color: #edf5ff;
  display: flex;
  justify-content: center;
  align-items: center;
  padding: 35px 18px;
}
.panel {
  width: 100%;
  max-width: 760px;
  padding: 42px;
  border: 1px solid #263b57;
  border-radius: 22px;
  background: #111e34;
}
.brand {
  color: #55d7c3;
  font-weight: bold;
  letter-spacing: 3px;
}
h1 {
  font-size: 32px;
  margin: 28px 0 10px;
}
.subtitle {
  color: #93a9c5;
  margin-bottom: 32px;
}
h3 {
  margin: 28px 0 14px;
}
.options {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
}
.options button {
  background: #0b1628;
  border: 1px solid #344963;
  border-radius: 12px;
  padding: 20px 10px;
  color: #eaf4ff;
  cursor: pointer;
}
.options button.active {
  border: 2px solid #50d7c1;
  background: #15344a;
}
.options strong, .options span {
  display: block;
}
.options span {
  margin-top: 8px;
  color: #91a9c6;
  font-size: 13px;
}
.sizes {
  grid-template-columns: repeat(3, 1fr);
}
.start {
  width: 100%;
  margin-top: 36px;
  padding: 17px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(100deg, #4bd3b7, #4d94f7);
  color: #081426;
  font-size: 17px;
  font-weight: bold;
  cursor: pointer;
}
.back {
  display: block;
  margin: 20px auto 0;
  border: none;
  background: transparent;
  color: #91a9c6;
  cursor: pointer;
}
@media (max-width: 600px) {
  .panel { padding: 24px 18px; }
  .options { gap: 7px; }
  .options button { padding: 15px 5px; }
}
</style>
