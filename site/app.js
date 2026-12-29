// Câu nói mẫu: chọn câu nào thì điện thoại bên cạnh hiện màn hình của câu đó.
const tabs = [...document.querySelectorAll('.lines button')]
const pick = (i, focus) => {
  tabs.forEach((t, k) => {
    const on = k === i
    t.setAttribute('aria-selected', on)
    t.tabIndex = on ? 0 : -1
    t.parentElement.classList.toggle('on', on)
    document.getElementById(t.getAttribute('aria-controls')).classList.toggle('on', on)
  })
  if (focus) tabs[i].focus()
}
tabs.forEach((t, i) => {
  t.addEventListener('click', () => pick(i))
  t.addEventListener('keydown', e => {
    const step = { ArrowDown: 1, ArrowRight: 1, ArrowUp: -1, ArrowLeft: -1 }[e.key]
    if (step) { e.preventDefault(); pick((i + step + tabs.length) % tabs.length, true) }
  })
})
if (matchMedia('(prefers-reduced-motion: reduce)').matches) document.querySelectorAll('video[autoplay]').forEach(v => { v.autoplay = false; v.pause() })

// Agent tự thao tác: mỗi việc là một kịch bản, đổi việc hay chạy lại thì kịch bản cũ tự dừng.
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches
const sim = document.getElementById('sim'), vet = document.getElementById('vet')
const E = n => sim.querySelector(`[data-e=${n}]`), T = n => sim.querySelector(`[data-t=${n}]`)
const phases = [...document.querySelectorAll('.pha li')], NAMES = ['Nghe', 'Hiểu', 'Xét rủi ro', 'Bấm', 'Soát lại']
let run = 0, held = false, seen = false, task = 'tin'
const STOP = {}
const wait = async ms => {
  const me = run
  if (!calm) for (let left = ms; left > 0;) {
    await new Promise(r => setTimeout(r, 50))
    if (me !== run) throw STOP
    if (!held && seen) left -= 50
  }
  if (me !== run) throw STOP
}
const log = (p, text, kind = '') => {
  phases.forEach((l, i) => l.classList.toggle('on', i === p))
  const li = document.createElement('li'), b = document.createElement('b'), s = document.createElement('span')
  b.textContent = kind === 'xong' ? 'Xong' : NAMES[p]; s.textContent = text; li.className = kind
  li.append(b, s); vet.append(li)
  while (vet.children.length > 9) vet.firstChild.remove()
}
const cap = (text, me) => { E('cap').classList.toggle('me', !!me); E('cap').lastElementChild.textContent = text }
const show = n => sim.querySelectorAll('.sc').forEach(s => s.classList.toggle('on', s.dataset.s === n))
const spot = el => {
  const a = sim.getBoundingClientRect(), r = el.getBoundingClientRect()
  return { x: r.left - a.left - sim.clientLeft, y: r.top - a.top - sim.clientTop, w: r.width, h: r.height }
}
const fly = async n => {
  const s = spot(T(n)); E('cur').classList.add('on')
  E('cur').style.transform = `translate(${s.x + s.w / 2}px,${s.y + s.h / 2}px)`
  await wait(680)
}
const press = () => { const c = E('cur'); c.classList.remove('bam'); void c.offsetWidth; c.classList.add('bam') }
const tap = async n => { await fly(n); press(); await wait(260) }
const type = async (el, text, ms) => { for (let i = 1; i <= text.length; i++) { el.textContent = text.slice(0, i); await wait(ms) } }
const card = (title, text, ask) => { const t = E('the'); t.children[0].textContent = title; t.children[1].textContent = text; t.classList.toggle('hoi', !!ask); t.classList.add('on') }
const reset = () => {
  vet.textContent = ''; show('nha'); cap('Vela đang nghe…')
  for (const n of ['cur', 'ring', 'the', 'di']) E(n).classList.remove('on')
  E('go').textContent = ''; E('loi').textContent = ''; E('tt').textContent = 'Đang gọi đến'
  E('chuong').style.display = 'block'; E('hengio').style.display = 'none'; E('dhten').textContent = 'Chuông báo'
  E('mau').style.fontSize = ''; T('num').style.left = ''; E('day').style.width = ''; T('nhac').style.display = ''
}
const hear = async text => { cap(`“${text}”`, true); log(0, `“${text}”`); await wait(1500) }
const PLAYS = {
  async tin() {
    await hear('Nhắn cho Lan là mẹ ăn cơm rồi')
    log(1, 'Việc: gửi tin. Người nhận: Lan'); cap('Để con soạn tin ạ.'); await wait(1100)
    log(3, 'Mở Zalo'); await tap('zalo'); show('ds'); await wait(500)
    log(3, 'Tìm thấy đúng một người tên Lan'); await tap('lan'); show('chat'); await wait(400)
    log(3, 'Gõ lời nhắn vào ô trống'); E('cur').classList.remove('on'); await type(E('go'), 'Mẹ ăn cơm rồi.', 55); await wait(300)
    log(2, 'Gửi tin là việc cần hỏi. Đọc lại và chờ đồng ý', 'hoi'); cap('Con gửi cho Lan: “Mẹ ăn cơm rồi” nhé?'); await wait(2300)
    await hear('Gửi đi con')
    for (const n of [3, 2, 1]) { cap(`Gửi sau ${n} giây. Nói «khoan» để dừng.`); await wait(950) }
    log(3, 'Soát lại nút Gửi rồi bấm'); await tap('gui'); E('go').textContent = ''; E('di').classList.add('on'); await wait(700)
    log(4, 'Tin đã nằm trong khung chat'); await wait(700); cap('Gửi cho Lan rồi ạ.'); log(4, 'Đã báo lại bằng lời', 'xong')
  },
  async gio() {
    await hear('Chỉ mẹ cách hẹn giờ đi con')
    log(1, 'Việc: hướng dẫn, để người dùng tự bấm'); cap('Con chỉ từng bước nhé.'); await wait(1100)
    log(2, 'Chỉ mở và chỉ dẫn, làm ngay được'); await wait(700)
    log(3, 'Mở Đồng hồ'); await tap('dongho'); show('dh'); E('cur').classList.remove('on'); await wait(600)
    const s = spot(T('hengio')); Object.assign(E('ring').style, { left: s.x + 6 + 'px', top: s.y - 9 + 'px', width: s.w - 12 + 'px', height: s.h + 18 + 'px' })
    E('ring').classList.add('on'); log(3, 'Khoanh nút Hẹn giờ, chờ người dùng bấm', 'hoi'); cap('Mẹ bấm vào chỗ khoanh cam ạ.'); await wait(3000)
    E('ring').classList.remove('on'); E('chuong').style.display = 'none'; E('hengio').style.display = 'block'; E('dhten').textContent = 'Hẹn giờ'
    log(4, 'Màn hình đã sang trang Hẹn giờ'); await wait(800); cap('Đúng rồi ạ. Lần sau mẹ tự làm được.'); log(4, 'Người dùng tự bấm được', 'xong')
  },
  async chu() {
    await hear('Chữ nhỏ quá, bác nhìn không ra')
    log(1, 'Không có lệnh nào được đọc tên. Ý là: phóng to chữ'); cap('Con chỉnh to lên ạ.'); await wait(1200)
    log(2, 'Đổi được, trả lại được: làm ngay'); await wait(700)
    log(3, 'Mở phần cỡ chữ'); await tap('caidat'); show('cd'); await wait(500)
    log(3, 'Kéo thanh trượt sang phải'); await fly('num'); press(); await wait(150)
    T('num').style.left = '82%'; E('day').style.width = '82%'; E('mau').style.fontSize = '32px'; await fly('dich'); await wait(500)
    log(4, 'Cỡ chữ đã đổi'); E('cur').classList.remove('on'); await wait(600); cap('Vừa mắt bác chưa ạ?'); log(4, 'Hỏi lại người dùng', 'xong')
  },
  async lua() {
    show('goi'); cap('Có cuộc gọi đến.'); await wait(900)
    log(0, 'Chuông reo. Đối chiếu danh bạ ngay trên máy'); card('Số lạ đang gọi', 'Số này không có trong danh bạ. Bác cẩn thận nhé.'); await wait(2600)
    E('the').classList.remove('on'); E('tt').textContent = 'Đang nói chuyện'; T('nhac').style.display = 'none'; log(0, 'Người dùng bắt máy'); await wait(500)
    await type(E('loi'), '“Tôi là công an. Chị chuyển tiền ngay, không được nói với ai.”', 38); await wait(400)
    log(1, 'Xưng công an, đòi chuyển tiền, bắt giữ bí mật'); await wait(900)
    log(2, 'Đủ dấu hiệu lừa đảo. Lên tiếng trước', 'hoi'); card('Cuộc gọi giống lừa đảo', 'Người gọi xưng là công an, đòi chuyển tiền.', true); cap('Bác cúp máy đi ạ, để con gọi cho Lan.'); await wait(3000)
    log(3, 'Người dùng bấm “Cúp máy, gọi Lan”'); T('cup').animate([{ transform: 'scale(1)' }, { transform: 'scale(.94)' }, { transform: 'scale(1)' }], 300); await wait(700)
    E('the').classList.remove('on'); show('nha'); cap('Con đang gọi cho Lan ạ.'); log(4, 'Cuộc gọi đã kết thúc, đang nối máy người thân', 'xong')
  },
}
const ORDER = Object.keys(PLAYS)
const start = async k => {
  run++; task = k; held = false; hold.textContent = 'Tạm dừng'
  document.querySelectorAll('.tasks button').forEach(b => b.setAttribute('aria-pressed', b.dataset.k === k))
  reset()
  try {
    await wait(700); await PLAYS[k]()
    if (!calm) { await wait(4200); start(ORDER[(ORDER.indexOf(k) + 1) % ORDER.length]) }
  } catch (e) { if (e !== STOP) throw e }
}
const hold = document.getElementById('dung')
hold.onclick = () => { held = !held; hold.textContent = held ? 'Chạy tiếp' : 'Tạm dừng' }
if (calm) hold.hidden = true
document.getElementById('lai').onclick = () => start(task)
document.querySelectorAll('.tasks button').forEach(b => { b.onclick = () => start(b.dataset.k) })
new IntersectionObserver(l => { seen = l[0].isIntersecting }, { threshold: .15 }).observe(sim)
start('tin')

// Biểu đồ: chạy lên một lần khi cuộn tới. Không có JS thì vẫn hiện đủ.
document.querySelectorAll('.o100 i').forEach((i, k) => i.style.setProperty('--k', k))
if (calm) document.querySelectorAll('.sodo').forEach(s => { s.pauseAnimations(); s.querySelectorAll('.hat').forEach(h => h.remove()) })
else {
  const io = new IntersectionObserver(l => l.forEach(e => { if (e.isIntersecting) { e.target.classList.remove('cho'); io.unobserve(e.target) } }), { threshold: .25 })
  document.querySelectorAll('.waf,.bars').forEach(x => { const p = document.createElement('div'); x.replaceWith(p); p.append(x); p.className = 'cho'; io.observe(p) })
}

// Bảy lớp: vòng và dòng chữ cùng số sáng cùng lúc, tự chạy khi đang nhìn thấy, rê chuột thì dừng ở lớp đó.
{
  const box = document.querySelector('.hl'), parts = [...box.querySelectorAll('[data-l]')]
  let at = 0, over = false, near = false
  const light = n => { at = n; parts.forEach(p => p.classList.toggle('on', +p.dataset.l === n)) }
  parts.forEach(p => p.addEventListener('pointerenter', () => { over = true; light(+p.dataset.l) }))
  box.addEventListener('pointerleave', () => { over = false })
  new IntersectionObserver(l => { near = l[0].isIntersecting }, { threshold: .2 }).observe(box)
  light(0)
  if (!calm) setInterval(() => { if (near && !over) light((at + 1) % 7) }, 1900)
}
