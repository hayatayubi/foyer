// A pretend Ring, for trying a debug build without a doorbell. Development only; the real app never uses it.
//   cd tools && npm i ws werift http_ece && node fake-ring.mjs camera.mp4     then POST /press or /motion to port 8790
import { spawn } from 'node:child_process'
import crypto from 'node:crypto'
import dgram from 'node:dgram'
import http from 'node:http'
import net from 'node:net'
import * as ece from 'http_ece'
import { MediaStreamTrack, RTCPeerConnection, RTCRtpCodecParameters } from 'werift'
import { WebSocketServer } from 'ws'

const clip = process.argv[2], ffmpeg = process.env.FFMPEG ?? 'ffmpeg'
const log = (...a) => console.log(new Date().toISOString().slice(11, 23), ...a)
let pushToken, tv

const varint = (n) => { const b = []; while (n > 127) { b.push((n % 128) | 128); n = Math.floor(n / 128) } return Buffer.from([...b, n]) }
const field = (id, v) => typeof v === 'number' ? Buffer.concat([varint(id * 8), varint(v)]) : Buffer.concat([varint(id * 8 + 2), varint(Buffer.byteLength(v)), Buffer.from(v)])
const frame = (tag, body) => Buffer.concat([Buffer.from([tag]), varint(body.length), body])

function alert(category) {
  const [pub, authSecret] = pushToken.split('.')
  const salt = crypto.randomBytes(16).toString('base64url'), us = crypto.createECDH('prime256v1'); us.generateKeys()
  const text = JSON.stringify({ data: {
    android_config: JSON.stringify({ category: `com.ring.pn.live-event.${category}` }),
    data: JSON.stringify({ device: { id: 7, name: 'Front door' }, event: { ding: { id: '1' } } }) } })
  const raw = ece.encrypt(Buffer.from(text), { version: 'aesgcm', authSecret, dh: pub, privateKey: us, salt })
  const header = (k, v) => field(7, Buffer.concat([field(1, k), field(2, v)]))
  tv.write(frame(8, Buffer.concat([field(3, 'x'), header('crypto-key', `dh=${us.getPublicKey('base64url')}`), header('encryption', `salt=${salt}`), field(9, crypto.randomUUID()), field(18, Date.now()), field(21, raw)])))
  log('sent', category)
}

net.createServer((s) => {
  log('push: TV connected'); tv = s
  s.once('data', () => s.write(Buffer.concat([Buffer.from([41]), frame(3, field(1, 'ok'))])))
  s.on('close', () => log('push: TV gone')); s.on('error', () => {})
}).listen(8791)

const web = http.createServer((req, res) => {
  let body = ''
  req.on('data', (d) => { body += d }).on('end', () => {
    log(req.method, req.url)
    const answers = { '/oauth': { access_token: 'a', refresh_token: 'r', expires_in: 3600 }, '/api/ring_devices': { doorbots: [{ id: 7, description: 'Front door' }] }, '/ticket': { ticket: 't' } }
    if (req.url === '/api/device') pushToken = JSON.parse(body).device.push_notification_token
    if (req.url === '/press') alert('ding')
    if (req.url === '/motion') alert('motion')
    res.end(JSON.stringify(answers[req.url] ?? {}))
  })
}).listen(8790)

// The simulated TV is only reachable over adb, which carries TCP. So the video goes that way too.
const overTcp = (ip, port) => net.createServer((s) => {
  const u = dgram.createSocket('udp4'); let rest = Buffer.alloc(0)
  log('video link open')
  u.on('message', (m) => { const n = Buffer.alloc(2); n.writeUInt16BE(m.length); s.write(Buffer.concat([n, m])) })
  s.on('data', (d) => { rest = Buffer.concat([rest, d]); while (rest.length > 1 && rest.length >= 2 + rest.readUInt16BE(0)) { const n = rest.readUInt16BE(0); u.send(rest.subarray(2, 2 + n), port, ip); rest = rest.subarray(2 + n) } })
  s.on('error', () => {}); s.on('close', () => u.close())
}).listen(8795)

process.on('unhandledRejection', (e) => log('problem:', e.message))
new WebSocketServer({ server: web, path: '/ws' }).on('connection', (ws) => {
  log('call started')
  const say = (method, body) => ws.send(JSON.stringify({ method, body: { doorbot_id: 7, session_id: 's', ...body } }))
  let pc, ff, bridge
  const udp = []
  ws.on('message', async (data) => {
    const { method, body } = JSON.parse(data)
    if (method !== 'ping' && method !== 'ice') log('TV says', method)
    if (method === 'ping') say('pong', {})
    if (method === 'ice') pc.addIceCandidate({ candidate: body.ice, sdpMLineIndex: body.mlineindex })
    if (method !== 'live_view') return
    say('session_created', {})
    pc = new RTCPeerConnection({ codecs: {
      audio: [new RTCRtpCodecParameters({ mimeType: 'audio/opus', clockRate: 48000, channels: 2 })],
      video: [new RTCRtpCodecParameters({ mimeType: 'video/H264', clockRate: 90000, rtcpFeedback: [{ type: 'nack' }, { type: 'nack', parameter: 'pli' }], parameters: 'packetization-mode=1;profile-level-id=42e01f;level-asymmetry-allowed=1' })] } })
    const tracks = ['audio', 'video'].map((kind) => new MediaStreamTrack({ kind }))
    pc.onIceCandidate.subscribe((c) => {
      const [, , kind, , ip, port] = c?.candidate.split(' ') ?? []
      if (kind?.toLowerCase() !== 'udp' || !net.isIPv4(ip) || bridge) return
      bridge = overTcp(ip, Number(port))
      say('ice', { ice: 'candidate:1 1 tcp 1518280447 127.0.0.1 8795 typ host tcptype passive', mlineindex: 0 })
    })
    pc.connectionStateChange.subscribe((s) => {
      log('call', s)
      if (s !== 'connected' || ff) return
      const ports = tracks.map((track, i) => { const u = dgram.createSocket('udp4'); u.bind(8800 + i); u.on('message', (m) => track.writeRtp(m)); udp.push(u); return 8800 + i })
      ff = spawn(ffmpeg, ['-loglevel', 'error', '-re', '-stream_loop', '-1', '-i', clip, '-map', '0:a', '-c:a', 'libopus', '-f', 'rtp', `rtp://127.0.0.1:${ports[0]}`,
        '-map', '0:v', '-vf', 'scale=504:-2,fps=12', '-c:v', 'libx264', '-profile:v', 'baseline', '-level', '3.1', '-tune', 'zerolatency', '-g', '12', '-bsf:v', 'dump_extra', '-f', 'rtp', '-payload_type', '96', `rtp://127.0.0.1:${ports[1]}?pkt_size=1100`], { stdio: 'inherit' })
    })
    await pc.setRemoteDescription({ type: 'offer', sdp: body.sdp })
    pc.getTransceivers().forEach((t) => { t.setDirection('sendonly'); t.sender.replaceTrack(tracks[t.kind === 'audio' ? 0 : 1]) })
    await pc.setLocalDescription(await pc.createAnswer())
    say('sdp', { type: 'answer', sdp: pc.localDescription.sdp })
  })
  ws.on('close', () => { log('call ended'); ff?.kill(); bridge?.close(); udp.forEach((u) => u.close()); pc?.close() })
})
log('Pretend Ring is ready')
