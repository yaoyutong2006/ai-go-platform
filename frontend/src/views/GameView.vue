<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '../api'

type GoColor = 'BLACK' | 'WHITE'

interface MoveDto {
  number: number
  color: GoColor
  x: number | null
  y: number | null
  pass: boolean
  gtp: string
  captured: number
}

interface CandidateDto {
  move: string
  x: number | null
  y: number | null
  pass: boolean
  visits: number
  winrate: number
  scoreLead: number
  prior: number
  pv: string[]
}

interface AnalysisDto {
  moveNumber: number | null
  visits: number
  blackWinrate: number
  blackScoreLead: number
  bestMove: string | null
  bestX: number | null
  bestY: number | null
  pass: boolean
  candidates: CandidateDto[]
  explanation: string | null
  source: string
}

interface ScoreDetail {
  blackStones: number
  whiteStones: number
  blackTerritory: number
  whiteTerritory: number
  neutralPoints: number
  komi: number
  blackTotal: number
  whiteTotal: number
  winner: string | null
  margin: number
  deadBlackCount: number
  deadWhiteCount: number
  ownershipUsed: boolean
  deadBlack: string[]
  deadWhite: string[]
}

interface GameState {
  id: number
  boardSize: number
  komi: number
  ruleType: string
  difficulty: string
  status: string
  result: string | null
  winner: string | null
  humanColor: GoColor
  blackPlayer: string
  whitePlayer: string
  currentTurn: GoColor | null
  gameOver: boolean
  moveCount: number
  blackCaptures: number
  whiteCaptures: number
  consecutivePasses: number
  board: Array<'B' | 'W' | null>
  moves: MoveDto[]
  scoreDetail: ScoreDetail | null
  analysis: AnalysisDto | null
  createdAt: string
  updatedAt: string
}

interface ApiEnvelope {
  success: boolean
  message?: string
  data: GameState
}

const AI_TIMEOUT = 240_000
const GTP_COLUMNS = 'ABCDEFGHJKLMNOPQRST'

const route = useRoute()
const router = useRouter()

const state = ref<GameState | null>(null)
const loading = ref(true)
const loadingText = ref('正在进入对局…')
const busy = ref(false)
const busyText = ref('')
const sgfBusy = ref(false)
const error = ref('')
const moveListEl = ref<HTMLElement | null>(null)

// ------------------------------------------------------------------ 派生状态

const size = computed(() => state.value?.boardSize ?? 9)
const stars = computed(() => starPoints(size.value))
const myTurn = computed(
  () => !!state.value && !state.value.gameOver && state.value.currentTurn === state.value.humanColor
)
const canPlay = computed(() => myTurn.value && !busy.value)
const canAct = computed(() => myTurn.value && !busy.value)
const lastMove = computed<MoveDto | null>(() => {
  const moves = state.value?.moves
  return moves && moves.length ? moves[moves.length - 1] : null
})
const lastMoveIndex = computed(() => {
  const m = lastMove.value
  if (!m || m.pass || m.x == null || m.y == null) return -1
  return m.y * size.value + m.x
})
const analysis = computed<AnalysisDto | null>(() => state.value?.analysis ?? null)
const analysisCurrent = computed(
  () => !!analysis.value && analysis.value.moveNumber === state.value?.moveCount
)
// 仅在「轮到你落子」且最近一次是主动分析时，在棋盘上标注推荐点
const suggestIndex = computed(() => {
  const s = state.value
  const a = analysis.value
  if (!s || !a || s.gameOver || busy.value || !myTurn.value) return -1
  if (a.source !== 'ANALYSIS' || !analysisCurrent.value || a.pass) return -1
  if (a.bestX == null || a.bestY == null) return -1
  return a.bestY * size.value + a.bestX
})
const canUndo = computed(() => {
  const s = state.value
  if (!s || s.gameOver || busy.value) return false
  return s.moves.some((m) => m.color === s.humanColor)
})
const myCaptures = computed(() => {
  const s = state.value
  if (!s) return 0
  return s.humanColor === 'BLACK' ? s.blackCaptures : s.whiteCaptures
})
const aiCaptures = computed(() => {
  const s = state.value
  if (!s) return 0
  return s.humanColor === 'BLACK' ? s.whiteCaptures : s.blackCaptures
})
const blackPct = computed(() => {
  const a = analysis.value
  if (!a) return 50
  return Math.max(0, Math.min(100, a.blackWinrate * 100))
})
// 胜率文字保留 1 位小数，白方 = 100 - 黑方，保证两者相加恰为 100%
const blackPctText = computed(() => (Math.round(blackPct.value * 10) / 10).toFixed(1))
const whitePctText = computed(() => (100 - Number(blackPctText.value)).toFixed(1))
// 进度条在极端胜率下保留一条细线，避免 0%/100% 时完全看不见
const blackBarWidth = computed(() => {
  const p = blackPct.value
  if (p <= 0) return 0
  if (p >= 100) return 100
  return Math.max(1.5, Math.min(98.5, p))
})

const resultTitle = computed(() => {
  const s = state.value
  if (!s || !s.gameOver) return ''
  const w = s.winner === 'BLACK' ? '黑方胜' : s.winner === 'WHITE' ? '白方胜' : '和棋'
  return s.result ? `${w} · ${s.result}` : w
})
const resultOutcome = computed(() => {
  const s = state.value
  if (!s || !s.gameOver) return ''
  if (!s.winner) return '双方战平'
  return s.winner === s.humanColor ? '恭喜，你赢了！' : 'AI 获胜，再接再厉'
})
const resultReason = computed(() => {
  const s = state.value
  if (!s || !s.gameOver) return ''
  if (s.result && s.result.endsWith('+R')) return '你选择了认输，对局结束'
  if (s.scoreDetail) {
    if (!s.scoreDetail.winner) return '双方连续停一手，终局数子：和棋'
    const side = s.scoreDetail.winner === 'BLACK' ? '黑方' : '白方'
    return `双方连续停一手，终局数子：${side}以 ${num(s.scoreDetail.margin)} 目优势获胜`
  }
  return '对局结束'
})

// ------------------------------------------------------------------ 工具函数

function starPoints(n: number): Set<number> {
  const table: Record<number, [number, number][]> = {
    9: [[2, 2], [6, 2], [4, 4], [2, 6], [6, 6]],
    13: [[3, 3], [9, 3], [6, 6], [3, 9], [9, 9]],
    19: [
      [3, 3], [9, 3], [15, 3],
      [3, 9], [9, 9], [15, 9],
      [3, 15], [9, 15], [15, 15]
    ]
  }
  return new Set((table[n] ?? []).map(([x, y]) => y * n + x))
}

function colLabel(x: number): string {
  return GTP_COLUMNS[x] ?? ''
}

function colorName(c: string | null | undefined): string {
  return c === 'BLACK' ? '黑棋' : c === 'WHITE' ? '白棋' : ''
}

function playerName(p: string | null | undefined): string {
  if (p === 'HUMAN') return '你'
  if (p === 'AI') return 'KataGo'
  return p || ''
}

function difficultyLabel(d: string | null | undefined): string {
  const names: Record<string, string> = { easy: '简单', medium: '中等', hard: '困难' }
  return names[d ?? ''] ?? (d || '中等')
}

function pct(v: number): string {
  return (Math.round(v * 1000) / 10).toFixed(1) + '%'
}

function signed(v: number): string {
  return (v > 0 ? '+' : '') + v.toFixed(1)
}

function num(v: number): string {
  return Number.isInteger(v) ? String(v) : v.toFixed(1)
}

function leadText(lead: number): string {
  if (Math.abs(lead) < 0.05) return '双方形势接近'
  return lead > 0 ? `黑方领先 ${lead.toFixed(1)} 目` : `白方领先 ${(-lead).toFixed(1)} 目`
}

function errMsg(e: unknown, fallback: string): string {
  const res = (e as { response?: { status?: number; data?: { message?: string } } })?.response
  if (res?.status === 401) {
    localStorage.removeItem('aigo_token')
    router.replace('/login')
    return '登录已过期，请重新登录'
  }
  return res?.data?.message || fallback
}

// ------------------------------------------------------------------ 初始化 / 请求

async function init() {
  loading.value = true
  error.value = ''
  const gameId = Number(route.query.gameId)
  try {
    if (gameId > 0) {
      loadingText.value = '正在加载对局…'
      const { data } = await api.get(`/games/${gameId}`)
      state.value = data.data
    } else {
      loadingText.value = '正在创建对局，AI 准备中…'
      const boardSize = Number(route.query.boardSize) || 19
      const difficulty = String(route.query.difficulty || 'medium')
      const color = String(route.query.color || 'black')
      const { data } = await api.post(
        '/games',
        { boardSize, difficulty, color },
        { timeout: AI_TIMEOUT }
      )
      state.value = data.data
      router.replace({
        path: '/game',
        query: { difficulty, boardSize: String(boardSize), color, gameId: String(data.data.id) }
      })
    }
  } catch (e) {
    state.value = null
    error.value = errMsg(e, '加载对局失败，请确认后端服务已启动')
  } finally {
    loading.value = false
  }
}

async function runAction(text: string, fn: () => Promise<{ data: ApiEnvelope }>) {
  if (busy.value) return
  busy.value = true
  busyText.value = text
  error.value = ''
  try {
    const res = await fn()
    state.value = res.data.data
  } catch (e) {
    error.value = errMsg(e, '请求失败，请稍后重试')
  } finally {
    busy.value = false
    busyText.value = ''
  }
}

function play(x: number, y: number) {
  const s = state.value
  if (!s || busy.value || !myTurn.value) return
  if (s.board[y * s.boardSize + x] !== null) return
  void runAction('AI 思考中…', () =>
    api.post(`/games/${s.id}/moves`, { x, y }, { timeout: AI_TIMEOUT })
  )
}

function passTurn() {
  const s = state.value
  if (!s || busy.value || !canAct.value) return
  void runAction('AI 思考中…', () => api.post(`/games/${s.id}/pass`, null, { timeout: AI_TIMEOUT }))
}

function undo() {
  const s = state.value
  if (!s || busy.value || !canUndo.value) return
  void runAction('正在悔棋…', () => api.post(`/games/${s.id}/undo`, null, { timeout: 60_000 }))
}

function resign() {
  const s = state.value
  if (!s || busy.value || !canAct.value) return
  if (!window.confirm('确定认输吗？本局将判定 AI 获胜。')) return
  void runAction('正在认输…', () => api.post(`/games/${s.id}/resign`, null, { timeout: 60_000 }))
}

function analyze() {
  const s = state.value
  if (!s || busy.value) return
  void runAction('KataGo 正在分析局面…', () =>
    api.post(`/games/${s.id}/analysis`, null, { timeout: AI_TIMEOUT })
  )
}

async function downloadSgf() {
  const s = state.value
  if (!s || sgfBusy.value) return
  sgfBusy.value = true
  error.value = ''
  try {
    const res = await api.get(`/games/${s.id}/sgf`, { responseType: 'blob', timeout: 30_000 })
    const url = URL.createObjectURL(res.data as Blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `aigo-game-${s.id}.sgf`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
  } catch (e) {
    error.value = errMsg(e, '导出 SGF 失败，请稍后重试')
  } finally {
    sgfBusy.value = false
  }
}

async function restart() {
  const s = state.value
  if (busy.value) return
  if (s && !s.gameOver && s.moveCount > 0) {
    if (!window.confirm('当前对局尚未结束，确定要重新开始一局吗？')) return
  }
  const boardSize = s?.boardSize ?? (Number(route.query.boardSize) || 19)
  const difficulty = s?.difficulty ?? String(route.query.difficulty || 'medium')
  const color = s ? s.humanColor.toLowerCase() : String(route.query.color || 'black')
  busy.value = true
  busyText.value = '正在创建新对局…'
  error.value = ''
  try {
    const { data } = await api.post(
      '/games',
      { boardSize, difficulty, color },
      { timeout: AI_TIMEOUT }
    )
    state.value = data.data
    router.replace({
      path: '/game',
      query: { difficulty, boardSize: String(boardSize), color, gameId: String(data.data.id) }
    })
  } catch (e) {
    error.value = errMsg(e, '创建新对局失败，请稍后重试')
  } finally {
    busy.value = false
    busyText.value = ''
  }
}

watch(
  () => state.value?.moves.length,
  async () => {
    await nextTick()
    const el = moveListEl.value
    if (el) el.scrollTop = el.scrollHeight
  }
)

onMounted(init)
</script>

<template>
  <main class="game-page">
    <header class="topbar">
      <div class="brand" @click="router.push('/')">弈 · AI GO</div>
      <button class="ghost-btn" @click="router.push('/')">返回首页</button>
    </header>

    <section v-if="loading" class="placeholder">
      <span class="spinner"></span>
      <p>{{ loadingText }}</p>
    </section>

    <section v-else-if="!state" class="placeholder">
      <p class="error-banner">{{ error || '无法加载对局' }}</p>
      <div class="placeholder-actions">
        <button @click="init">重试</button>
        <button class="ghost-btn" @click="router.push('/difficulty')">重新选择难度</button>
        <button class="ghost-btn" @click="router.push('/')">返回首页</button>
      </div>
    </section>

    <section v-else class="game-layout">
      <div class="board-panel">
        <div class="board-heading">
          <div>
            <h1>围棋对弈</h1>
            <p>中国规则 · 贴目 {{ num(state.komi) }} 目 · 对局 #{{ state.id }}</p>
          </div>
          <span class="size-badge">{{ state.boardSize }} 路</span>
        </div>

        <div class="board-wrap">
          <div class="board-area">
            <div class="board-rows">
              <span v-for="y in size" :key="y">{{ size - y + 1 }}</span>
            </div>
            <div
              class="board"
              :class="state.humanColor === 'BLACK' ? 'preview-black' : 'preview-white'"
              :style="{
                gridTemplateColumns: `repeat(${size}, 1fr)`,
                gridTemplateRows: `repeat(${size}, 1fr)`
              }"
            >
              <button
                v-for="(cell, index) in state.board"
                :key="index"
                class="point"
                :class="{ playable: canPlay && cell === null }"
                :disabled="busy || !myTurn || cell !== null"
                :title="cell ? '' : `${colLabel(index % size)}${size - Math.floor(index / size)}`"
                @click="play(index % size, Math.floor(index / size))"
              >
                <span class="cross"></span>
                <span v-if="stars.has(index)" class="star-dot"></span>
                <span v-if="cell" class="stone" :class="cell === 'B' ? 'black' : 'white'"></span>
                <span
                  v-if="index === lastMoveIndex"
                  class="last-mark"
                  :class="lastMove?.color === 'BLACK' ? 'on-black' : 'on-white'"
                ></span>
                <span v-if="index === suggestIndex" class="suggest-mark"></span>
              </button>
            </div>
            <div class="board-cols">
              <span v-for="x in size" :key="x">{{ colLabel(x - 1) }}</span>
            </div>
          </div>

          <div v-if="busy" class="thinking">
            <span class="spinner small"></span>{{ busyText }}
          </div>
        </div>

        <p v-if="error" class="error-banner">{{ error }}</p>

        <div class="game-actions">
          <button :disabled="!canUndo" @click="undo">悔棋</button>
          <button :disabled="!canAct" @click="passTurn">停一手</button>
          <button :disabled="busy" @click="analyze">教练分析</button>
          <button :disabled="busy || sgfBusy" @click="downloadSgf">
            {{ sgfBusy ? '导出中…' : '导出 SGF' }}
          </button>
          <button :disabled="busy" @click="restart">重新开始</button>
          <button class="danger" :disabled="!canAct" @click="resign">认输</button>
        </div>
      </div>

      <aside class="side-panel">
        <h2>对局信息</h2>

        <div class="stats-grid">
          <div class="stat">
            <span>AI 难度</span>
            <strong>{{ difficultyLabel(state.difficulty) }}</strong>
          </div>
          <div class="stat">
            <span>你执</span>
            <strong>{{ colorName(state.humanColor) }}</strong>
          </div>
          <div class="stat">
            <span>手数</span>
            <strong>{{ state.moveCount }}</strong>
          </div>
          <div class="stat" title="你提掉 AI 的棋子数 / AI 提掉你的棋子数">
            <span>提子 你/AI</span>
            <strong>{{ myCaptures }}/{{ aiCaptures }}</strong>
          </div>
        </div>

        <div v-if="state.gameOver" class="result-card">
          <div class="result-main">{{ resultTitle }}</div>
          <div class="result-outcome">{{ resultOutcome }}</div>
          <p class="result-reason">{{ resultReason }}</p>

          <template v-if="state.scoreDetail">
            <div class="score-row">
              <span>黑方（{{ playerName(state.blackPlayer) }}）</span>
              <strong>{{ num(state.scoreDetail.blackTotal) }} 目</strong>
            </div>
            <p class="score-break">
              子 {{ state.scoreDetail.blackStones }} + 空 {{ state.scoreDetail.blackTerritory }}
            </p>
            <div class="score-row">
              <span>白方（{{ playerName(state.whitePlayer) }}）</span>
              <strong>{{ num(state.scoreDetail.whiteTotal) }} 目</strong>
            </div>
            <p class="score-break">
              子 {{ state.scoreDetail.whiteStones }} + 空 {{ state.scoreDetail.whiteTerritory }} +
              贴目 {{ num(state.scoreDetail.komi) }}
            </p>
            <p v-if="state.scoreDetail.deadBlackCount || state.scoreDetail.deadWhiteCount" class="score-break">
              死子：黑 {{ state.scoreDetail.deadBlackCount }} 颗<template v-if="state.scoreDetail.deadBlack.length">（{{ state.scoreDetail.deadBlack.join('、') }}）</template>，白
              {{ state.scoreDetail.deadWhiteCount }} 颗<template v-if="state.scoreDetail.deadWhite.length">（{{ state.scoreDetail.deadWhite.join('、') }}）</template>
            </p>
            <p class="score-note">
              {{
                state.scoreDetail.ownershipUsed
                  ? '死子与地界由 KataGo 形势判断辅助判定'
                  : 'KataGo 未参与终局判断，按盘面直接数子'
              }}
              · 中立点 {{ state.scoreDetail.neutralPoints }}
            </p>
          </template>
        </div>

        <div v-else-if="busy" class="status-card ai">
          <span class="spinner small"></span>
          <strong>{{ busyText }}</strong>
        </div>

        <div v-else-if="myTurn" class="status-card mine">
          <span class="turn-stone" :class="state.humanColor === 'BLACK' ? 'black' : 'white'"></span>
          <strong>轮到你落子（{{ colorName(state.humanColor) }}）</strong>
        </div>

        <div v-else class="status-card ai">
          <span class="turn-stone" :class="state.currentTurn === 'BLACK' ? 'black' : 'white'"></span>
          <strong>等待 AI 落子…</strong>
        </div>

        <div class="section">
          <div class="section-title">
            <h2>形势判断</h2>
            <span v-if="analysis" class="tag">
              {{ analysis.source === 'AI_MOVE' ? 'AI 应手分析' : '主动分析' }} · {{ analysis.visits }} visits
            </span>
          </div>

          <template v-if="analysis">
            <div class="eval-bar">
              <div class="eval-black" :style="{ width: blackBarWidth + '%' }"></div>
              <div class="eval-white"></div>
            </div>
            <div class="eval-labels">
              <span>黑 {{ blackPctText }}%</span>
              <span class="eval-lead">{{ leadText(analysis.blackScoreLead) }}</span>
              <span>白 {{ whitePctText }}%</span>
            </div>

            <p v-if="analysis.explanation" class="explain">{{ analysis.explanation }}</p>

            <table v-if="analysis.candidates.length" class="cand-table">
              <thead>
                <tr>
                  <th>候选</th>
                  <th>黑胜率</th>
                  <th>目差</th>
                  <th>参考图</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="(c, i) in analysis.candidates"
                  :key="i"
                  :class="{ top: (c.pass ? 'pass' : c.move) === analysis.bestMove }"
                >
                  <td>
                    <b>{{ c.pass ? '停一手' : c.move }}</b>
                    <small>{{ c.visits }}v</small>
                  </td>
                  <td>{{ pct(c.winrate) }}</td>
                  <td>{{ signed(c.scoreLead) }}</td>
                  <td class="pv">{{ c.pv.slice(0, 3).join(' ') }}</td>
                </tr>
              </tbody>
            </table>

            <p v-if="!analysisCurrent" class="stale-note">
              该评估针对第 {{ analysis.moveNumber }} 手后的局面，点击「教练分析」可评估当前局面。
            </p>
          </template>
          <p v-else class="hint">
            还没有评估数据。点击「教练分析」，让 KataGo 判断当前形势并给出推荐点。
          </p>
        </div>

        <div class="section">
          <div class="section-title">
            <h2>棋谱记录</h2>
            <span class="tag">{{ state.moveCount }} 手</span>
          </div>
          <div ref="moveListEl" class="move-list">
            <p v-if="!state.moves.length" class="hint">暂无落子，点击棋盘开始对局。</p>
            <div
              v-for="m in state.moves"
              :key="m.number"
              class="move-row"
              :class="{ latest: m.number === state.moveCount }"
            >
              <span class="move-no">{{ m.number }}</span>
              <span class="mini-stone" :class="m.color === 'BLACK' ? 'black' : 'white'"></span>
              <span class="move-coord">{{ m.pass ? '停一手' : m.gtp }}</span>
              <span class="move-who" :class="{ you: m.color === state.humanColor }">
                {{ m.color === state.humanColor ? '你' : 'AI' }}
              </span>
              <span v-if="m.captured" class="move-cap">提 {{ m.captured }}</span>
            </div>
          </div>
        </div>
      </aside>
    </section>
  </main>
</template>

<style scoped>
* { box-sizing: border-box; }

.game-page {
  min-height: 100vh;
  background: radial-gradient(ellipse at top, #12233d, #080f1e 70%);
  color: #edf5ff;
}

.topbar {
  height: 70px;
  padding: 0 5%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #26364d;
}

.brand { color: #58d7c2; font-weight: bold; cursor: pointer; letter-spacing: 1px; }

button {
  cursor: pointer;
  color: #eaf3ff;
  background: #17263c;
  border: 1px solid #354963;
  border-radius: 9px;
  padding: 10px 16px;
  font-family: inherit;
}

button:disabled { opacity: 0.45; cursor: not-allowed; }

.ghost-btn { background: transparent; }

.placeholder {
  max-width: 460px;
  margin: 18vh auto 0;
  padding: 32px;
  text-align: center;
  background: #111e34;
  border: 1px solid #293c56;
  border-radius: 18px;
  color: #b9cbe2;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
}

.placeholder-actions { display: flex; flex-wrap: wrap; gap: 10px; justify-content: center; }

.spinner {
  display: inline-block;
  width: 22px;
  height: 22px;
  border: 3px solid #2a4366;
  border-top-color: #55d7c3;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
  flex: none;
}

.spinner.small { width: 13px; height: 13px; border-width: 2px; }

@keyframes spin { to { transform: rotate(360deg); } }

.game-layout {
  max-width: 1280px;
  margin: 28px auto;
  padding: 0 20px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 360px;
  gap: 22px;
  align-items: start;
}

.board-panel, .side-panel {
  background: #111e34;
  border: 1px solid #293c56;
  border-radius: 18px;
  padding: 22px;
}

.board-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18px;
}

.board-heading h1 { margin: 0 0 8px; font-size: 25px; }
.board-heading p { margin: 0; color: #91a8c4; }
.size-badge {
  color: #63d8c6;
  border: 1px solid #2c5a63;
  background: #0d2530;
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 13px;
  white-space: nowrap;
}

.board-wrap {
  position: relative;
  width: min(100%, 720px);
  margin: auto;
  padding: 16px;
  background: #d9ad70;
  border-radius: 5px;
  box-shadow: inset 0 0 18px #91622c;
}

.board-area {
  display: grid;
  grid-template-columns: 18px minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr) 18px;
  grid-template-areas:
    'rows board'
    '. cols';
  column-gap: 5px;
  row-gap: 3px;
}

.board-rows, .board-cols {
  font-size: 11px;
  font-weight: 700;
  color: #6b4a26;
  user-select: none;
}

.board-rows {
  grid-area: rows;
  display: flex;
  flex-direction: column;
}

.board-rows span { flex: 1; display: flex; align-items: center; justify-content: center; }

.board-cols { grid-area: cols; display: flex; flex-direction: row; }
.board-cols span { flex: 1; display: flex; align-items: center; justify-content: center; }

.board {
  grid-area: board;
  width: 100%;
  aspect-ratio: 1;
  display: grid;
  background: #d9ad70;
}

.point {
  position: relative;
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
  min-width: 0;
  min-height: 0;
  cursor: default;
}

.point:disabled { opacity: 1; cursor: default; }
.point.playable { cursor: pointer; }

.cross {
  position: absolute;
  width: 100%;
  height: 1px;
  background: #55402b;
  top: 50%;
  left: 0;
}

.point::after {
  content: '';
  position: absolute;
  height: 100%;
  width: 1px;
  background: #55402b;
  left: 50%;
  top: 0;
}

.star-dot {
  position: absolute;
  width: 26%;
  height: 26%;
  top: 37%;
  left: 37%;
  border-radius: 50%;
  background: #3b2a18;
  z-index: 1;
}

.stone {
  position: absolute;
  width: 88%;
  height: 88%;
  top: 6%;
  left: 6%;
  z-index: 2;
  border-radius: 50%;
  box-shadow: 1px 2px 4px #503b28;
}

.stone.black, .turn-stone.black {
  background: radial-gradient(circle at 35% 30%, #555, #050505 65%);
}

.stone.white, .turn-stone.white {
  background: radial-gradient(circle at 35% 30%, #fff, #c8c8c8 75%);
}

.last-mark {
  position: absolute;
  width: 24%;
  height: 24%;
  top: 38%;
  left: 38%;
  border-radius: 50%;
  z-index: 3;
  box-shadow: 0 0 4px rgba(255, 90, 90, 0.9);
}

.last-mark.on-black { background: #ff6b6b; }
.last-mark.on-white { background: #e03131; }

.suggest-mark {
  position: absolute;
  width: 46%;
  height: 46%;
  top: 27%;
  left: 27%;
  border: 2px dashed #17b89a;
  border-radius: 10px;
  z-index: 3;
  box-shadow: 0 0 6px rgba(23, 184, 154, 0.7);
  pointer-events: none;
}

.point.playable:hover .cross::after {
  content: '';
  position: absolute;
  left: 50%;
  top: 0;
  transform: translate(-50%, -50%);
  width: 78%;
  aspect-ratio: 1;
  border-radius: 50%;
}

.preview-black .point.playable:hover .cross::after {
  background: radial-gradient(circle at 35% 30%, rgba(85, 85, 85, 0.7), rgba(5, 5, 5, 0.7) 65%);
}

.preview-white .point.playable:hover .cross::after {
  background: radial-gradient(circle at 35% 30%, rgba(255, 255, 255, 0.9), rgba(205, 205, 205, 0.9) 75%);
}

.thinking {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-radius: 999px;
  background: rgba(8, 15, 32, 0.9);
  border: 1px solid #3a5578;
  color: #dff7f2;
  font-size: 13px;
  white-space: nowrap;
  z-index: 6;
  box-shadow: 0 8px 26px rgba(0, 0, 0, 0.45);
}

.error-banner {
  margin: 14px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: #3a1a22;
  border: 1px solid #7c3b47;
  color: #ffb3bd;
  font-size: 13px;
  line-height: 1.5;
}

.placeholder .error-banner { margin: 0; width: 100%; }

.game-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
  margin-top: 18px;
}

.danger { border-color: #a34e5a; color: #ff9caa; }

.side-panel h2 { margin: 0 0 12px; font-size: 17px; }

.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}

.stat {
  background: #0b1729;
  border: 1px solid #22344d;
  border-radius: 10px;
  padding: 9px 4px;
  text-align: center;
  min-width: 0;
}

.stat span { display: block; font-size: 11px; color: #7e95b3; margin-bottom: 3px; white-space: nowrap; }
.stat strong { font-size: 14px; color: #eaf4ff; }

.status-card {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
  padding: 12px 14px;
  background: #0b1729;
  border: 1px solid #22344d;
  border-radius: 12px;
  font-size: 14px;
}

.status-card.mine { border-color: #2f7f73; background: #0e2a2b; }
.status-card.ai { color: #b8c9df; }

.turn-stone {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  flex: none;
}

.result-card {
  margin-top: 14px;
  padding: 15px 16px;
  border-radius: 14px;
  background: linear-gradient(140deg, #15334a, #11243c);
  border: 1px solid #2e5a6c;
}

.result-main { font-size: 19px; font-weight: 700; color: #eafffb; }
.result-outcome { color: #63d8c6; font-weight: 600; margin: 6px 0 2px; font-size: 14px; }
.result-reason { color: #91a8c4; font-size: 12px; margin: 0 0 8px; line-height: 1.5; }

.score-row {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-top: 8px;
  font-size: 13.5px;
  gap: 8px;
}

.score-break { margin: 2px 0 0; font-size: 11.5px; color: #8299b7; line-height: 1.5; }
.score-note { margin: 10px 0 0; font-size: 11px; color: #6f87a6; line-height: 1.6; }

.section { margin-top: 22px; }

.section-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  gap: 8px;
}

.section-title h2 { margin: 0; }

.tag {
  font-size: 11px;
  color: #7fd9c9;
  border: 1px solid #2c4c5f;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}

.eval-bar {
  height: 12px;
  border-radius: 999px;
  overflow: hidden;
  display: flex;
  background: #e8e8e8;
  border: 1px solid #2c405a;
}

.eval-black { background: linear-gradient(90deg, #0c0c0c, #3d3d3d); transition: width 0.5s ease; }
.eval-white { flex: 1; background: linear-gradient(90deg, #f4f4f4, #cfcfcf); }

.eval-labels {
  display: flex;
  justify-content: space-between;
  margin-top: 6px;
  font-size: 12px;
  color: #9db3cf;
}

.eval-lead { color: #63d8c6; font-weight: 600; }

.explain {
  margin: 10px 0 0;
  font-size: 12.5px;
  line-height: 1.7;
  color: #c3d4e8;
  background: #0b1729;
  border: 1px solid #22344d;
  border-radius: 10px;
  padding: 10px 12px;
}

.cand-table { width: 100%; border-collapse: collapse; margin-top: 12px; font-size: 12px; }

.cand-table th {
  color: #7e95b3;
  font-weight: 500;
  text-align: left;
  padding: 3px 4px 6px;
  border-bottom: 1px solid #263a55;
  white-space: nowrap;
}

.cand-table td { padding: 6px 4px; border-bottom: 1px solid #1c2c44; vertical-align: top; }
.cand-table tr.top td { color: #dff7f2; }
.cand-table small { color: #7e95b3; margin-left: 4px; font-size: 10.5px; }
.cand-table .pv { color: #8fa6c2; font-size: 11px; line-height: 1.5; word-break: break-word; }

.hint { color: #7e95b3; font-size: 12.5px; line-height: 1.7; margin: 0; }

.stale-note { color: #d9a55b; font-size: 11.5px; line-height: 1.6; margin: 10px 0 0; }

.move-list {
  max-height: 220px;
  overflow-y: auto;
  border: 1px solid #22344d;
  border-radius: 10px;
  background: #0b1629;
  padding: 5px;
}

.move-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 7px;
  font-size: 12.5px;
  border-radius: 6px;
  color: #c6d6ea;
}

.move-row.latest { background: #142c46; color: #fff; }

.move-no { width: 24px; text-align: right; color: #7e95b3; font-variant-numeric: tabular-nums; }

.mini-stone { width: 12px; height: 12px; border-radius: 50%; flex: none; }
.mini-stone.black { background: #111; border: 1px solid #5a5a5a; }
.mini-stone.white { background: #f2f2f2; border: 1px solid #999; }

.move-coord { font-weight: 600; min-width: 42px; }

.move-who {
  margin-left: auto;
  font-size: 11px;
  color: #7e95b3;
  border: 1px solid #2c415c;
  border-radius: 4px;
  padding: 0 5px;
}

.move-who.you { color: #63d8c6; border-color: #2f6a63; }
.move-cap { color: #ffb073; font-size: 11px; white-space: nowrap; }

@media (max-width: 980px) {
  .game-layout { grid-template-columns: 1fr; }
  .side-panel { order: 2; }
}

@media (max-width: 560px) {
  .board-panel, .side-panel { padding: 14px; }
  .board-wrap { padding: 10px; }
  .stats-grid { grid-template-columns: repeat(2, 1fr); }
  .game-actions button { padding: 9px 12px; flex: 1 1 30%; }
}
</style>
