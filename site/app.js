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
