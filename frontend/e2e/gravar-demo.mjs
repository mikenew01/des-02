import { chromium } from 'playwright'
import { mkdirSync, rmSync } from 'node:fs'

const URL_BASE = process.env.DEMO_URL ?? 'http://localhost:8082'
const SAIDA = process.env.DEMO_OUT ?? './e2e/saida'
const LARGURA = 1280
const ALTURA = 800

rmSync(SAIDA, { recursive: true, force: true })
mkdirSync(SAIDA, { recursive: true })

// Cursor falso: o Playwright nao desenha o ponteiro no video. Sem isso o espectador ve campos
// preenchendo sozinhos e nao entende que houve interacao.
const CURSOR = `
  const ponto = document.createElement('div')
  ponto.id = '__cursor'
  ponto.style.cssText = [
    'position:fixed','z-index:2147483647','width:18px','height:18px','left:0','top:0',
    'margin:-9px 0 0 -9px','border-radius:50%','pointer-events:none',
    'background:rgba(255,120,0,.35)','border:2px solid rgba(255,120,0,.95)',
    'box-shadow:0 0 0 4px rgba(255,120,0,.15)','transition:transform .08s ease-out',
  ].join(';')
  document.body.appendChild(ponto)
  document.addEventListener('mousemove', (e) => {
    ponto.style.transform = 'translate(' + e.clientX + 'px,' + e.clientY + 'px)'
  }, true)
  document.addEventListener('mousedown', () => { ponto.style.background = 'rgba(255,120,0,.75)' }, true)
  document.addEventListener('mouseup', () => { ponto.style.background = 'rgba(255,120,0,.35)' }, true)
`

const navegador = await chromium.launch({ args: ['--force-color-profile=srgb'] })
const contexto = await navegador.newContext({
  viewport: { width: LARGURA, height: ALTURA },
  locale: 'pt-BR',
  timezoneId: 'America/Sao_Paulo',
  recordVideo: { dir: SAIDA, size: { width: LARGURA, height: ALTURA } },
})
await contexto.addInitScript(CURSOR)

let conta = '(nao determinada)'
const pagina = await contexto.newPage()
await pagina.mouse.move(LARGURA / 2, ALTURA / 2)

const pausa = (ms) => pagina.waitForTimeout(ms)

/** Move o ponteiro ate o elemento em passos visiveis e clica. */
async function apontarEClicar(alvo, { passos = 22, antes = 260, depois = 420 } = {}) {
  await alvo.scrollIntoViewIfNeeded()
  const caixa = await alvo.boundingBox()
  if (!caixa) throw new Error('elemento sem caixa: ' + alvo)
  await pagina.mouse.move(caixa.x + caixa.width / 2, caixa.y + caixa.height / 2, { steps: passos })
  await pausa(antes)
  await pagina.mouse.down()
  await pausa(90)
  await pagina.mouse.up()
  await pausa(depois)
}

/** A espera precisa existir ANTES do clique: a resposta pode chegar antes de registrarmos o listener. */
async function aplicarFiltros() {
  const resposta = pagina.waitForResponse((r) => r.url().includes('balances') && r.ok(), { timeout: 15000 })
  await apontarEClicar(pagina.getByRole('button', { name: 'Aplicar filtros' }))
  await resposta.catch(() => pagina.waitForLoadState('networkidle'))
}

/** Rolagem em passos: um jump seco fica ilegivel no video. */
async function rolar(total, { passos = 14, intervalo = 45 } = {}) {
  const fatia = Math.round(total / passos)
  for (let i = 0; i < passos; i++) {
    await pagina.mouse.wheel(0, fatia)
    await pausa(intervalo)
  }
  await pausa(250)
}

async function digitar(alvo, texto, { atraso = 55 } = {}) {
  await apontarEClicar(alvo, { depois: 120 })
  await alvo.pressSequentially(texto, { delay: atraso })
  await pausa(320)
}

try {
// ---------------------------------------------------------------- 1. catalogo
await pagina.goto(URL_BASE, { waitUntil: 'networkidle' })
await pagina.getByRole('table').waitFor()
await pausa(1200)
await rolar(520)
await pausa(1500)
await rolar(-520)
await pausa(600)

// ---------------------------------------------------------------- 2. filtro por saldo
await digitar(pagina.locator('input[type="number"]').first(), '500')
await aplicarFiltros()
await pausa(1500)

// ---------------------------------------------------------------- 3. paginacao
const paginaDois = pagina.getByRole('button', { name: 'Página 2' })
if (await paginaDois.count()) {
  await apontarEClicar(paginaDois)
  await pausa(1300)
}

// ---------------------------------------------------------------- 4. abrir uma conta
const primeiraLinha = pagina.locator('[role="link"]').first()
const rotulo = await primeiraLinha.getAttribute('aria-label')
const contaEscolhida = rotulo.replace('Abrir detalhes da conta ', '').trim()
conta = contaEscolhida
await apontarEClicar(primeiraLinha)
await pagina.waitForURL('**/contas/**')
await pausa(1800)
await rolar(620)
await pausa(1800)

// ---------------------------------------------------------------- 5. consulta direta pelo UUID
await pagina.goBack()
await pagina.getByRole('table').waitFor()
await pausa(700)

const campoConta = pagina.locator('#filter-account-id')
await digitar(campoConta, contaEscolhida, { atraso: 12 })
await aplicarFiltros()
await pausa(1500)

await apontarEClicar(pagina.locator('[role="link"]').first())
await pagina.waitForURL('**/contas/**')
await pausa(2000)
await rolar(700)
await pausa(2200)

} catch (erro) {
  console.error('FALHOU:', erro.message)
} finally {
  await contexto.close()
  await navegador.close()
  console.log('conta usada na demo:', conta)
}
