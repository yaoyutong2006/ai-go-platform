<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import api from '../api'

interface GameSummary {
  id: number
  boardSize: number
  difficulty: string
  status: string
  blackPlayer: string
  whitePlayer: string
  humanColor: 'BLACK' | 'WHITE'
  result: string | null
  winner: string | null
  moveCount: number
  createdAt: string
  updatedAt: string
}

interface Stats {
  totalGames: number
  wins: number
  losses: number
  draws: number
  winRate: number
  updatedAt: string | null
}

const router = useRouter()
const username = ref('棋手')
const status = ref('连接中…')
const stats = ref<Stats | null>(null)
const games = ref<GameSummary[]>([])

const diffNames: Record<string, string> = { easy: '简单', medium: '中等', hard: '困难' }

function handleAuthError(e: unknown): boolean {
  if ((e as { response?: { status?: number } })?.response?.status === 401) {
    localStorage.removeItem('aigo_token')
    router.replace('/login')
    return true
  }
  return false
}

onMounted(async () => {
  try {
    const { data } = await api.get('/user/profile')
    username.value = data.data.username
    status.value = '服务已连接'
  } catch (e) {
    if (handleAuthError(e)) return
    status.value = '后端连接异常'
  }

  try {
    const { data } = await api.get('/health')
    const k = data.data?.katago
    const aiText: Record<string, string> = {
      RUNNING: 'KataGo 已就绪',
      STARTING: 'KataGo 启动中…',
      IDLE: 'KataGo 启动中…',
      DISABLED: 'AI 引擎已停用',
      MISCONFIGURED: 'AI 引擎未配置',
      DOWN: 'AI 引擎离线'
    }
    if (status.value === '服务已连接') {
      status.value += ' · ' + (aiText[k as string] ?? `AI 引擎 ${k ?? '未知'}`)
    }
  } catch {
    // 健康检查失败不影响页面其余内容
  }

  const [statsRes, gamesRes] = await Promise.allSettled([api.get('/user/stats'), api.get('/games')])
  if (statsRes.status === 'fulfilled') stats.value = statsRes.value.data.data
  if (gamesRes.status === 'fulfilled') games.value = gamesRes.value.data.data ?? []
})

function logout() {
  localStorage.removeItem('aigo_token')
  router.push('/login')
}

function diffName(d: string): string {
  return diffNames[d] ?? d
}

function fmtTime(iso: string | null): string {
  return iso ? iso.replace('T', ' ').slice(5, 16) : ''
}

function openGame(id: number) {
  router.push({ path: '/game', query: { gameId: String(id) } })
}
</script>

<template>
  <div>
    <header>
      <b><i>弈</i> AI GO · 智弈</b>
      <span>
        {{ username }}　
        <button class="ghost" @click="logout">退出</button>
      </span>
    </header>

    <main>
      <p class="eyebrow">YOUR NEXT MOVE STARTS HERE</p>
      <h1>让每一步，<em>更有智慧。</em></h1>
      <p class="muted">在线围棋对弈与教学平台 · 中国规则 · 贴目 7.5 目</p>
      <p>
        <button @click="$router.push('/difficulty')">
          开始对弈
        </button>
        　<small>● {{ status }}</small>
      </p>
      <p v-if="stats" class="record-line">
        已对弈 {{ stats.totalGames }} 局 · {{ stats.wins }} 胜 {{ stats.losses }} 负<template v-if="stats.draws"> {{ stats.draws }} 和</template>
        · 胜率 {{ Number(stats.winRate).toFixed(1) }}%
      </p>

      <section class="cards">
        <article>
          <strong>◉　AI 对手</strong>
          <p>从 9 路入门到 19 路实战，逐步挑战不同棋力的 AI。</p>
          <small>已接入 KataGo · 三档难度 · 9 / 13 / 19 路</small>
        </article>
        <article>
          <strong>✧　AI 教练</strong>
          <p>复盘关键手、理解局势判断，让每盘棋都成为进步。</p>
          <small>KataGo 形势分析与推荐点已上线 · DeepSeek 讲解后续接入</small>
        </article>
        <article>
          <strong>⌘　棋局档案</strong>
          <p>保存对局记录与 SGF，回看自己的成长轨迹。</p>
          <small>对局自动存档 · 支持 SGF 导出与战绩统计</small>
        </article>
      </section>

      <section v-if="games.length" class="recent">
        <div class="recent-head">
          <h2>最近对局</h2>
          <span class="muted">点击卡片可继续对局或复盘</span>
        </div>
        <div class="recent-grid">
          <article v-for="g in games.slice(0, 6)" :key="g.id" class="game-card" @click="openGame(g.id)">
            <div class="gc-top">
              <strong>#{{ g.id }} · {{ g.boardSize }} 路 · {{ diffName(g.difficulty) }}</strong>
              <span class="gc-badge" :class="g.status === 'FINISHED' ? 'done' : 'live'">
                {{ g.status === 'FINISHED' ? '已结束' : '进行中' }}
              </span>
            </div>
            <p>你执{{ g.humanColor === 'BLACK' ? '黑' : '白' }} vs KataGo（{{ g.humanColor === 'BLACK' ? '白' : '黑' }}）</p>
            <small>
              {{ g.result ? '结果 ' + g.result : g.moveCount + ' 手' }} · {{ fmtTime(g.updatedAt) }}
            </small>
          </article>
        </div>
      </section>

      <footer>AI GO PLATFORM　 ·　 人机对弈 · 形势分析 · 棋谱档案</footer>
    </main>
  </div>
</template>

<style scoped>
.record-line {
  margin: 10px 0 0;
  color: #9db3cf;
  font-size: 13px;
}

.recent { margin-top: 46px; }

.recent-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.recent-head h2 { margin: 0; font-size: 20px; }
.recent-head .muted { font-size: 12px; margin: 0; }

.recent-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
}

.game-card {
  padding: 16px 18px;
  cursor: pointer;
  transition: border-color 0.2s, transform 0.2s;
}

.game-card:hover {
  border-color: #4b8f9e;
  transform: translateY(-2px);
}

.gc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 14px;
}

.gc-badge {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}

.gc-badge.done { color: #9db3cf; border: 1px solid #3a4f6c; }
.gc-badge.live { color: #63d8c6; border: 1px solid #2f6a63; background: #0e2a2b; }

.game-card p {
  margin: 10px 0 8px;
  font-size: 12.5px;
  min-height: 0;
}

.game-card small { font-size: 11.5px; }

@media (max-width: 700px) {
  .recent-grid { grid-template-columns: 1fr; }
  .recent-head { flex-direction: column; gap: 4px; }
}
</style>
