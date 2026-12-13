const assert = require('node:assert/strict')
const { spawnSync } = require('node:child_process')
const { mkdirSync, mkdtempSync, rmSync, symlinkSync, writeFileSync } = require('node:fs')
const { createServer } = require('node:net')
const { tmpdir } = require('node:os')
const { join, resolve } = require('node:path')
const { test } = require('node:test')

function fixture(t) {
  const home = mkdtempSync(join(tmpdir(), 'doctor-'))
  t.after(() => rmSync(home, { recursive: true, force: true }))
  const bin = join(home, 'bin')
  mkdirSync(bin)
  symlinkSync('/usr/bin/dirname', join(bin, 'dirname'))
  symlinkSync('/usr/bin/sed', join(bin, 'sed'))

  function stub(path, script) {
    writeFileSync(join(home, path), `#!/bin/bash\n${script}\n`, { mode: 0o755 })
  }

  stub('bin/docker', `
case "$*" in
  'compose version --short') echo "$COMPOSE_VERSION" ;;
  'version --format {{.Server.Version}}') [[ -z "$DAEMON_DOWN" ]] && echo 29.0.0 ;;
  'compose config --format json postgres') printf '%s\\n' "$POSTGRES_CONFIG" ;;
  'compose port postgres 5432') [[ -n "$RUNNING_POSTGRES" ]] && echo "$RUNNING_POSTGRES" ;;
  *) exit 1 ;;
esac`)

  function localTools() {
    stub('bin/java', `printf '    java.home = %s\\nopenjdk version "21.0.10"\\n' "$HOME" >&2`)
    const cachedJdk = '.gradle/jdks/temurin-25/bin'
    mkdirSync(join(home, cachedJdk), { recursive: true })
    symlinkSync(join(bin, 'java'), join(home, cachedJdk, 'java'))
    stub(`${cachedJdk}/javac`, 'echo "javac 25.0.5"')
    stub('bin/npm', 'echo 10.9.4')
    stub('bin/node', `
if [[ "$1" == --version ]]; then
  echo "$NODE_VERSION"
else
  exec "$REAL_NODE" "$@"
fi`)
  }

  function run(mode, overrides = {}) {
    const result = spawnSync('/bin/bash', ['scripts/doctor.sh', mode], {
      cwd: resolve(__dirname, '..'),
      encoding: 'utf8',
      env: {
        PATH: bin,
        HOME: home,
        COMPOSE_VERSION: 'v2.20.0',
        NODE_VERSION: 'v22.12.0',
        REAL_NODE: process.execPath,
        SERVER_PORT: '0',
        POSTGRES_CONFIG: postgresConfig(0),
        ...overrides,
      },
    })
    assert.ifError(result.error)
    return { status: result.status, output: result.stdout + result.stderr }
  }
  return { bin, run, localTools }
}

function postgresConfig(port) {
  return JSON.stringify({
    services: { postgres: { ports: [{ host_ip: '127.0.0.1', published: String(port), target: 5432, protocol: 'tcp' }] } },
  })
}

test('Compose accepts the minimum and a newer major version without Java and Node.js', (t) => {
  const { run } = fixture(t)
  for (const version of ['v2.20.0', '5.8.1-desktop.1']) {
    const { status, output } = run('compose', { COMPOSE_VERSION: version })
    assert.equal(status, 0, output)
    assert.match(output, /PASS  Docker 데몬/)
    assert.doesNotMatch(output, /Java|Node\.js/)
  }
})

test('Compose reports tool and daemon failures and returns a failure code', (t) => {
  const { bin, run } = fixture(t)
  const old = run('compose', { COMPOSE_VERSION: 'v2.19.9', DAEMON_DOWN: '1' })
  assert.equal(old.status, 1, old.output)
  assert.match(old.output, /Docker Compose \(v2\.19\.9, v2\.20 이상 필요\)/)
  assert.match(old.output, /Docker 데몬 연결 실패/)

  rmSync(join(bin, 'docker'))
  const missing = run('compose')
  assert.equal(missing.status, 1, missing.output)
  assert.match(missing.output, /Docker CLI 및 Docker Compose v2\.20 이상 필요/)
})

test('local mode reports missing Java and Node.js with the required versions', (t) => {
  const { run } = fixture(t)
  const { status, output } = run('local')
  assert.equal(status, 1, output)
  assert.match(output, /FAIL  Gradle 실행용 Java 17 이상 필요/)
  assert.match(output, /FAIL  Node\.js 22\.12\.0 이상 필요/)
})

test('local mode accepts the cached JDK 25 with Java 21 and rejects pre-22.12 Node.js', (t) => {
  const { run, localTools } = fixture(t)
  localTools()
  const { status, output } = run('local', { NODE_VERSION: 'v22.11.9' })
  assert.equal(status, 1, output)
  assert.match(output, /PASS  Gradle 실행용 Java \(21\)/)
  assert.match(output, /PASS  백엔드 JDK \(javac 25\.0\.5\)/)
  assert.match(output, /FAIL  Node\.js \(v22\.11\.9, 22\.12\.0 이상 필요\)/)
})

test('local mode detects overridden TCP ports and accepts a publication from its running DB', async (t) => {
  const { run, localTools } = fixture(t)
  localTools()
  const listener = createServer()
  await new Promise((resolve, reject) => {
    listener.once('error', reject)
    listener.listen(0, '127.0.0.1', resolve)
  })
  t.after(() => new Promise((resolve) => listener.close(resolve)))
  const { port } = listener.address()
  const env = { POSTGRES_CONFIG: postgresConfig(port), SERVER_PORT: String(port), SERVER_ADDRESS: '127.0.0.1' }
  const conflict = run('local', env)
  assert.equal(conflict.status, 1, conflict.output)
  assert.ok(conflict.output.includes(`FAIL  PostgreSQL TCP 포트 ${port} 이미 사용 중`), conflict.output)
  assert.ok(conflict.output.includes(`FAIL  백엔드 TCP 포트 ${port} 이미 사용 중`), conflict.output)

  const running = run('local', { ...env, RUNNING_POSTGRES: `127.0.0.1:${port}` })
  assert.equal(running.status, 1, running.output)
  assert.ok(running.output.includes(`PASS  PostgreSQL TCP 포트 ${port} (이 프로젝트의 DB 실행 중)`), running.output)
  assert.ok(running.output.includes(`FAIL  백엔드 TCP 포트 ${port} 이미 사용 중`), running.output)
})
