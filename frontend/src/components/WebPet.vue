<template>
  <template v-if="!pet.hidden">
    <div
      ref="petRef"
      class="web-pet"
      :class="[`is-${visualState}`, `mood-${mood}`, { 'is-sway': visualState === 'idle' }]"
      :style="{ left: x + 'px', top: y + 'px' }"
      @pointerenter="onEnter"
      @pointerleave="onLeave"
      @pointerdown="onDown"
      @contextmenu.prevent
    >
      <transition name="bubble">
        <div v-if="bubbleText" class="pet-bubble">{{ bubbleText }}</div>
      </transition>

      <!-- 悬浮时露出的两个小开关：提醒 / 隐藏（触屏用长按菜单） -->
      <div v-if="controlsVisible && !menuVisible" class="pet-tools" @pointerdown.stop @click.stop>
        <button
          class="pet-tool"
          :title="pet.reminderEnabled ? '关闭日记提醒' : '开启日记提醒'"
          @click="toggleReminder"
        >
          <AppIcon :name="pet.reminderEnabled ? 'check-circle' : 'ban'" :size="14" />
        </button>
        <button class="pet-tool" title="隐藏桌宠（双击宠物可直接去写日记）" @click="hidePet">
          <AppIcon name="eye" :size="14" />
        </button>
      </div>

      <!-- 长按 0.6 秒弹出的菜单（触屏主要入口，PC 也能用） -->
      <div v-if="menuVisible" class="pet-menu" @pointerdown.stop @click.stop>
        <button class="pet-menu-item" @click="toggleReminder">
          <AppIcon :name="pet.reminderEnabled ? 'check-circle' : 'ban'" :size="15" />
          <span>{{ pet.reminderEnabled ? '关闭日记提醒' : '开启日记提醒' }}</span>
        </button>
        <button class="pet-menu-item" @click="goWriteFromMenu">
          <AppIcon name="edit" :size="15" /><span>去写日记</span>
        </button>
        <button class="pet-menu-item" @click="hidePet">
          <AppIcon name="eye" :size="15" /><span>隐藏桌宠</span>
        </button>
      </div>

      <!-- 今天的记录状态角标：温和提示，不评判 -->
      <span class="pet-badge" :class="{ pending: !pet.wroteToday }">{{ moodBadge }}</span>

      <img
        class="pet-img"
        :src="IMAGES[visualState]"
        alt="桌宠"
        draggable="false"
      />
    </div>
  </template>

  <!-- 一键隐藏后保留一个极小的入口，随时可以喊它回来 -->
  <button v-else class="pet-restore" title="显示桌宠" @click="showPet">
    <AppIcon name="eye" :size="14" /><span>桌宠</span>
  </button>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { usePetStore } from '../stores/pet'
import { useUserStore } from '../stores/user'
import { emotionInfo } from '../utils/constants'
import idleImg from '../assets/pet/idle.png'
import hoverImg from '../assets/pet/hover.png'
import clickImg from '../assets/pet/click.png'
import talkImg from '../assets/pet/talk.png'
import dragImg from '../assets/pet/drag.png'

const router = useRouter()
const pet = usePetStore()
const user = useUserStore()

const IMAGES = { idle: idleImg, hover: hoverImg, click: clickImg, talk: talkImg, drag: dragImg }
const STORAGE_KEY = 'web-pet-position'
const CELEBRATE_KEY = 'web-pet-streak-celebrated'
const MILESTONES = [3, 7, 14, 30, 60, 100]

const ymd = (d = new Date()) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

// 点击台词：与项目整体口径统一（复用悄悄话兜底 / 主页提醒的原句），每个心情 3 句变体
// 原桌宠 demo 那几句玩闹话已按用户确认删除
const CLICK_LINES = {
  pending: [
    '点一下情绪，再补一句话，今天的日记就完成啦',
    '想说的时候，我在这里听',
    '记录不用很长，一句也算数'
  ],
  happy: [
    '愿这份美好的心情，能延续一整天 ☀️',
    '看你开心的样子，我也跟着亮起来了',
    '今天的好心情，值得好好收着'
  ],
  calm: [
    '安安静静的一天，也很好',
    '陪你待一会儿，不急',
    '今天的平静，就轻轻记下来吧'
  ],
  tired: [
    '累了就休息，爱自己是第一优先级',
    '今天辛苦啦，先照顾好自己',
    '不用勉强，慢慢来就可以'
  ],
  anxious: [
    '焦虑时，请记得：你已经做得很好了 ✨',
    '慢慢呼吸，我在这里陪你',
    '不着急，我们一点点来'
  ],
  low: [
    '慢慢来也没关系，你在努力已经很棒了',
    '今天有点沉也没关系，我陪着你',
    '不用一个人扛着，我在这儿'
  ],
}
const LINES = {
  pending: [
    '今天还没记下心情呢，想写的时候点我呀',
    '我在这里等你，慢慢来就好',
    '有空的话，和我说说今天吧',
    '没关系，什么时候记录都可以'
  ],
  happy: [
    '看你开心的样子，我也跟着亮起来了',
    '这份好心情，值得好好收着',
    '愿意的话，把今天的高兴记下来吧',
    '开心的时候，也别忘了照顾自己'
  ],
  calm: [
    '安安静静的一天，也很好',
    '陪你待一会儿，不急',
    '今天的平静，就轻轻记下来吧',
    '这样稳稳地过一天，挺好的'
  ],
  tired: [
    '累了就歇一会儿，我陪你',
    '今天辛苦啦，先照顾好自己',
    '不用勉强，慢慢来就可以',
    '把事情放一放，喘口气也没关系'
  ],
  anxious: [
    '慢慢呼吸，我在这里陪你',
    '不着急，我们一点点来',
    '心里的结，不必今天就解开',
    '先喝口水，歇一歇再说'
  ],
  low: [
    '今天有点沉也没关系，我陪着你',
    '不用急着好起来，慢慢走就好',
    '你愿意说出来，就已经很勇敢了',
    '我在这儿，不用一个人扛着'
  ],
}
const REMINDER_LINES = [
  '今天还没写日记哦，想说的时候点我一下',
  '留一句话给今天吧，哪怕只有一句',
  '我来提醒你啦：今天的心情还没记下呢'
]
const MILESTONE_LINES = {
  3: '小小的坚持，真可爱',
  7: '谢谢你每天来见我',
  14: '日子被你一点点攒亮了',
  30: '这份温柔的坚持，送给你',
  60: '谢谢你一直带着我',
  100: '我们一起走了好远呀✨',
}
// 情绪编号 → 桌宠心情（字典唯一真源见 utils/constants.js）
const EMO_TO_MOOD = {
  1: 'happy', 7: 'happy', 8: 'happy',   // 开心 / 兴奋 / 满足
  2: 'calm', 9: 'calm',                 // 平静 / 其他
  3: 'tired',                           // 疲惫
  6: 'anxious',                         // 焦虑
  4: 'low', 5: 'low',                   // 难过 / 生气
}
// 非交互时的默认形象：未写=站立等待；疲惫=漂浮休息；焦虑=指向气泡陪你聊；开心=闭眼笑
const MOOD_IMAGE = {
  pending: 'idle', happy: 'talk', calm: 'idle', tired: 'drag', anxious: 'click', low: 'idle',
}

const petRef = ref(null)
const x = ref(0)
const y = ref(0)
const state = ref('idle') // idle | hover | click | talk | drag（交互态）
const bubbleText = ref('')
const hovering = ref(false)
const controlsVisible = ref(false)
const menuVisible = ref(false)

const mood = computed(() =>
  pet.wroteToday ? (EMO_TO_MOOD[Number(pet.todayEmotion)] || 'calm') : 'pending')
const moodBadge = computed(() =>
  pet.wroteToday ? `今天 · ${emotionInfo(pet.todayEmotion).label}` : '今天 · 待记录')
const visualState = computed(() => {
  if (state.value === 'drag') return 'drag'
  if (state.value === 'click') return 'click'
  if (state.value === 'hover') return 'hover'
  if (state.value === 'talk') return 'talk'
  return MOOD_IMAGE[mood.value] || 'idle'
})
const currentPool = () => LINES[mood.value] || LINES.calm

let dragging = false
let moved = false
let startX = 0
let startY = 0
let originX = 0
let originY = 0
let bubbleTimer = null
let stateTimer = null
let talkTimer = null
let reminderTimer = null
let singleClickTimer = null
let longPressTimer = null
let longPressed = false
let lastTapAt = 0
let lastLine = ''
let moodInited = false

function clamp(px, py) {
  const w = petRef.value?.offsetWidth || 180
  const h = petRef.value?.offsetHeight || 180
  return {
    x: Math.min(Math.max(px, 0), Math.max(0, window.innerWidth - w)),
    y: Math.min(Math.max(py, 0), Math.max(0, window.innerHeight - h))
  }
}

function savePosition() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ x: x.value, y: y.value }))
  } catch (e) { /* 隐私模式下 localStorage 不可用，忽略 */ }
}

function pickLine(pool) {
  const list = pool?.length ? pool : LINES.calm
  let line
  do {
    line = list[Math.floor(Math.random() * list.length)]
  } while (line === lastLine && list.length > 1)
  lastLine = line
  return line
}

/** 统一说话入口：气泡 + 形象 + 结束后自动恢复并排下一次自动说话 */
function say(line, ms = 2800, visual = 'talk') {
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  state.value = visual
  bubbleText.value = line
  bubbleTimer = setTimeout(() => {
    bubbleText.value = ''
    bubbleTimer = null
  }, ms)
  stateTimer = setTimeout(() => {
    stateTimer = null
    restoreState()
    scheduleTalk()
  }, ms)
}

function restoreState() {
  if (pet.hidden) return
  state.value = hovering.value ? 'hover' : 'idle'
}

function scheduleTalk() {
  clearTimeout(talkTimer)
  talkTimer = setTimeout(() => {
    talkTimer = null
    if (pet.hidden || dragging || state.value === 'click') { scheduleTalk(); return }
    say(pickLine(currentPool()), 2600)
  }, 8000 + Math.random() * 12000) // 8~20 秒随机
}

/** 连续打卡达标：每个里程碑只庆祝一次， localStorage 按用户浏览器记住 */
function checkMilestone(n) {
  if (!n || n <= 0 || dragging) return
  let done = 0
  try { done = Number(localStorage.getItem(CELEBRATE_KEY) || 0) || 0 } catch (e) { /* 忽略 */ }
  const hit = [...MILESTONES].reverse().find(m => n >= m && m > done)
  if (!hit) return
  try { localStorage.setItem(CELEBRATE_KEY, String(hit)) } catch (e) { /* 忽略 */ }
  say(`连续 ${hit} 天啦，${MILESTONE_LINES[hit] || '谢谢你一直来找我'}`, 3800)
}

/** 温和提醒：开启后每天只主动提醒一次，用户关掉就彻底不打扰 */
function maybeRemind() {
  clearTimeout(reminderTimer)
  if (!pet.reminderEnabled || !user.isLoggedIn || pet.wroteToday || pet.hidden) return
  let shown = ''
  try { shown = localStorage.getItem('petReminderShown_' + ymd()) || '' } catch (e) { /* 忽略 */ }
  if (shown === ymd()) return
  reminderTimer = setTimeout(() => {
    reminderTimer = null
    if (!pet.reminderEnabled || pet.wroteToday || pet.hidden || dragging) return
    say(pickLine(REMINDER_LINES), 3600)
    try { localStorage.setItem('petReminderShown_' + ymd(), ymd()) } catch (e) { /* 忽略 */ }
  }, 2500)
}

function onEnter() {
  hovering.value = true
  controlsVisible.value = true
  if (!dragging && !stateTimer) state.value = 'hover'
}

function onLeave() {
  hovering.value = false
  controlsVisible.value = false
  if (!dragging && !stateTimer) state.value = 'idle'
}

function onDown(e) {
  if (e.button !== undefined && e.button !== 0) return
  // 点宠物任意处先收起长按菜单（菜单自身的 pointerdown 已 stop，不会走到这里）
  menuVisible.value = false
  longPressed = false
  dragging = true
  moved = false
  startX = e.clientX
  startY = e.clientY
  originX = x.value
  originY = y.value
  state.value = 'drag'
  clearTimeout(bubbleTimer)
  bubbleText.value = ''
  clearTimeout(stateTimer)
  stateTimer = null
  clearTimeout(talkTimer)
  talkTimer = null
  clearTimeout(singleClickTimer)
  singleClickTimer = null
  // 长按 600ms 弹菜单；一旦拖动超过 3px 就在 onMove 里取消
  clearTimeout(longPressTimer)
  longPressTimer = setTimeout(() => {
    longPressTimer = null
    longPressed = true
    menuVisible.value = true
    state.value = hovering.value ? 'hover' : 'idle'
  }, 600)
  e.preventDefault() // 防止选中文字 / 原生拖拽
  window.addEventListener('pointermove', onMove)
  window.addEventListener('pointerup', onUp)
  window.addEventListener('pointercancel', onUp)
}

function onMove(e) {
  if (!dragging) return
  const dx = e.clientX - startX
  const dy = e.clientY - startY
  if (!moved && (Math.abs(dx) > 3 || Math.abs(dy) > 3)) {
    moved = true
    clearTimeout(longPressTimer) // 是拖拽，不是长按
    longPressTimer = null
  }
  const pos = clamp(originX + dx, originY + dy)
  x.value = pos.x
  y.value = pos.y
}

function onUp() {
  if (!dragging) return
  dragging = false
  clearTimeout(longPressTimer)
  longPressTimer = null
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
  window.removeEventListener('pointercancel', onUp)
  if (longPressed) {
    longPressed = false // 长按已弹菜单，这次抬手不算点击
    return
  }
  if (moved) {
    savePosition()
    restoreState()
    scheduleTalk()
  } else {
    handleTap()
  }
}

/** 自己判定双击：onDown 里 preventDefault 会屏蔽浏览器原生 dblclick，不能靠 @dblclick */
function handleTap() {
  const now = Date.now()
  if (now - lastTapAt < 340) {
    lastTapAt = 0
    clearTimeout(singleClickTimer)
    singleClickTimer = null
    clearTimeout(bubbleTimer)
    clearTimeout(stateTimer)
    bubbleText.value = ''
    router.push('/diary/write')
    return
  }
  lastTapAt = now
  clearTimeout(singleClickTimer)
  singleClickTimer = setTimeout(() => {
    singleClickTimer = null
    doClick()
  }, 340)
}

function doClick() {
  // 点击台词也按当天心情走，与自动说话 / 悄悄话同一口径
  say(pickLine(CLICK_LINES[mood.value] || CLICK_LINES.calm), 2000, 'click')
}

function goWriteFromMenu() {
  menuVisible.value = false
  router.push('/diary/write')
}

function toggleReminder() {
  pet.setReminder(!pet.reminderEnabled)
  if (pet.reminderEnabled) {
    try { localStorage.removeItem('petReminderShown_' + ymd()) } catch (e) { /* 忽略 */ }
    maybeRemind()
  } else {
    clearTimeout(reminderTimer)
    reminderTimer = null
  }
}

function hidePet() {
  pet.setHidden(true)
  controlsVisible.value = false
  menuVisible.value = false
  bubbleText.value = ''
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  bubbleTimer = stateTimer = null
}

function showPet() {
  pet.setHidden(false)
  state.value = 'idle'
  scheduleTalk()
}

function onResize() {
  const pos = clamp(x.value, y.value)
  x.value = pos.x
  y.value = pos.y
}

// 写完日记 / 情绪变化时，桌宠立刻换形象和台词（首次加载不打扰）
watch([() => pet.wroteToday, () => pet.todayEmotion], ([w, e], [ow, oe]) => {
  if (!pet.loaded) return
  if (!moodInited) { moodInited = true; return }
  if (w !== ow || e !== oe) {
    if (w && e) say(`收到啦，今天是「${emotionInfo(e).label}」，我陪你待一会儿`, 3000)
    else if (!w) say(pickLine(LINES.pending), 3000)
  }
})

// 连续打卡达标时触发专属对话
watch(() => pet.streak, (n, o) => { if (n > 0 && n > o) checkMilestone(n) })

// 提醒开关变化
watch(() => pet.reminderEnabled, (v) => {
  if (v) {
    try { localStorage.removeItem('petReminderShown_' + ymd()) } catch (e) { /* 忽略 */ }
    maybeRemind()
  } else {
    clearTimeout(reminderTimer)
    reminderTimer = null
  }
})

onMounted(() => {
  let saved = null
  try { saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null') } catch (e) { /* 坏数据忽略 */ }
  const w = petRef.value?.offsetWidth || 180
  const h = petRef.value?.offsetHeight || 180
  const pos = clamp(
    Number.isFinite(saved?.x) ? saved.x : window.innerWidth - w - 24,
    Number.isFinite(saved?.y) ? saved.y : window.innerHeight - h - 24
  )
  x.value = pos.x
  y.value = pos.y
  window.addEventListener('resize', onResize)
  scheduleTalk()
  pet.refresh().then(() => {
    moodInited = true
    checkMilestone(pet.streak)
    maybeRemind()
  })
})

onBeforeUnmount(() => {
  clearTimeout(bubbleTimer)
  clearTimeout(stateTimer)
  clearTimeout(talkTimer)
  clearTimeout(reminderTimer)
  clearTimeout(singleClickTimer)
  clearTimeout(longPressTimer)
  bubbleTimer = stateTimer = talkTimer = reminderTimer = singleClickTimer = longPressTimer = null
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
  window.removeEventListener('pointercancel', onUp)
  window.removeEventListener('resize', onResize)
})
</script>

<style scoped>
.web-pet {
  position: fixed;
  z-index: 9999;
  width: 180px;
  cursor: grab;
  touch-action: none;
  user-select: none;
  -webkit-user-select: none;
}
.web-pet:active { cursor: grabbing; }

.pet-img {
  display: block;
  width: 100%;
  height: auto;          /* 保持原图比例，不变形 */
  pointer-events: none;
  -webkit-user-drag: none;
  transform-origin: 50% 92%;
  transition: filter 0.3s ease, transform 0.2s ease;
}
/* 未写日记：稍微安静一点的色调；已写：恢复原本鲜亮形象 */
.mood-pending .pet-img { filter: saturate(0.72); }
.is-sway .pet-img { animation: pet-sway 1.6s ease-in-out infinite; }
.is-hover .pet-img { transform: scale(1.04); }
.is-click .pet-img { animation: pet-pop 0.35s ease; }
@keyframes pet-sway {
  0%, 100% { transform: rotate(-3deg); }
  50%      { transform: rotate(3deg); }
}
@keyframes pet-pop {
  0%   { transform: scale(1); }
  45%  { transform: scale(1.07); }
  100% { transform: scale(1); }
}

/* CSS 气泡：角色头顶上方，不遮挡脸部 */
.pet-bubble {
  position: absolute;
  left: 50%;
  bottom: calc(100% + 10px);
  transform: translateX(-50%);
  max-width: 260px;
  padding: 8px 14px;
  border-radius: 14px;
  background: #fff;
  color: #5a6b5a;
  font-size: 13px;
  line-height: 1.4;
  white-space: normal;
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.14);
  pointer-events: none;
}
.pet-bubble::after {
  content: '';
  position: absolute;
  top: 100%;
  left: 50%;
  transform: translateX(-50%);
  border: 7px solid transparent;
  border-top-color: #fff;
}
.bubble-enter-active,
.bubble-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.bubble-enter-from,
.bubble-leave-to { opacity: 0; transform: translateX(-50%) translateY(6px); }

/* 悬浮时的小开关 */
.pet-tools {
  position: absolute;
  right: -4px;
  bottom: 6px;
  display: flex;
  gap: 4px;
}
.pet-tool {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 1px solid rgba(140, 160, 140, 0.25);
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.94);
  color: #6d866e;
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}
.pet-tool:hover { background: #fff; color: #3c7a48; }

/* 长按弹出的小菜单（触屏主要入口） */
.pet-menu {
  position: absolute;
  right: 0;
  bottom: calc(100% + 8px);
  z-index: 2;
  display: flex;
  flex-direction: column;
  min-width: 132px;
  padding: 5px;
  border: 1px solid rgba(140, 160, 140, 0.22);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.97);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.16);
}
.pet-menu-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: #5a6b5a;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
  white-space: nowrap;
}
.pet-menu-item:hover { background: var(--c-accent-tint, #f2f8f2); color: #3c7a48; }

/* 今天的状态角标：不评判，只陈述 */
.pet-badge {
  position: absolute;
  left: -4px;
  bottom: 8px;
  padding: 3px 8px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.92);
  color: #5a6b5a;
  font-size: 11px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  pointer-events: none;
}
.pet-badge.pending { color: #a58a5c; }

/* 隐藏后保留的小入口 */
.pet-restore {
  position: fixed;
  right: 16px;
  bottom: 16px;
  z-index: 9999;
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 7px 11px;
  border: 1px solid rgba(140, 160, 140, 0.25);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.94);
  color: #5a6b5a;
  font-size: 12px;
  cursor: pointer;
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.12);
}
.pet-restore:hover { background: #fff; color: #3c7a48; }
</style>
