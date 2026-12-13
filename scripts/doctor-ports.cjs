const { readFileSync } = require('node:fs')
const { createServer } = require('node:net')

const [backendPort, backendHost, runningDatabase] = process.argv.slice(2)
const listeners = []

function fail(message, hint) {
  console.error(`FAIL  ${message}\n      ${hint}`)
  process.exitCode = 1
}

function reserve(port, host) {
  return new Promise((resolve, reject) => {
    const server = createServer((socket) => socket.destroy())
    server.once('error', reject)
    server.listen({ port, host, exclusive: true }, () => {
      // 다음 서비스도 같은 포트를 요청하면 기동 전에 충돌이 드러난다.
      listeners.push(server)
      resolve()
    })
  })
}

async function checkPort(service, port, host, hint) {
  if (!/^\d{1,5}$/.test(port) || Number(port) > 65535) {
    fail(`${service} TCP 포트 (${port})는 0~65535여야 합니다.`, hint)
    return
  }
  if (Number(port) === 0) {
    console.log(`PASS  ${service} TCP 포트 (자동 할당)`)
    return
  }
  try {
    await reserve(Number(port), host)
    console.log(`PASS  ${service} TCP 포트 ${port} 사용 가능`)
  } catch (error) {
    const reason = error.code === 'EADDRINUSE' ? '이미 사용 중' : `바인딩 실패 (${error.code})`
    fail(`${service} TCP 포트 ${port} ${reason}`, hint)
  }
}

async function checkDatabase(config) {
  const services = JSON.parse(config).services
  const mysql = Boolean(services?.mysql)
  const service = mysql ? 'mysql' : 'postgres'
  const label = mysql ? 'MySQL' : 'PostgreSQL'
  const target = mysql ? 3306 : 5432
  const published = services?.[service]?.ports?.find(
    (port) => port.target === target && (port.protocol ?? 'tcp') === 'tcp',
  )
  if (!published) {
    fail(`${label} TCP 포트 공개 설정 없음`, `Compose의 ${service} 서비스에 컨테이너 포트 ${target}를 공개하세요.`)
    return
  }
  const port = String(published.published ?? 0)
  const host = published.host_ip ?? '0.0.0.0'
  const address = host.includes(':') ? `[${host}]` : host
  if (runningDatabase === `${address}:${port}`) {
    console.log(`PASS  ${label} TCP 포트 ${port} (이 프로젝트의 DB 실행 중)`)
  } else if (/^\d+-\d+$/.test(port)) {
    console.log(`INFO  ${label} TCP 포트 (Compose가 ${port} 범위에서 할당)`)
  } else {
    await checkPort(label, port, host, '점유 프로세스를 중지하거나 .env의 DB_PORT와 백엔드 DB_URL을 맞춰 변경하세요.')
  }
}

async function main() {
  const config = readFileSync(0, 'utf8').trim()
  try {
    if (config) await checkDatabase(config)
    await checkPort('백엔드', backendPort, backendHost || undefined, '점유 프로세스를 중지하거나 SERVER_PORT를 변경하세요.')
    await checkPort('Vite', '5173', 'localhost', '5173 포트를 점유한 프로세스를 중지한 뒤 make fe를 실행하세요.')
  } finally {
    for (const listener of listeners) listener.close()
  }
}

main().catch(() => fail('로컬 TCP 포트 확인 실패', 'Compose 설정과 Node.js 설치를 확인하세요.'))
