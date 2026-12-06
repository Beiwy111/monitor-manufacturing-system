import test from 'node:test'
import assert from 'node:assert/strict'
import * as THREE from 'three'
import { BusinessFlightCurve, flightCycle, flightProgress, flightTailSample, FLIGHT_STYLE } from '../src/components/command-center/flightMotion.mjs'

const from = { longitude: 114.085947, latitude: 22.547 }
const to = { longitude: 116.405285, latitude: 39.904989 }
const geographicPoint = (point, radius) => {
  const lon = point.longitude * Math.PI / 180, lat = point.latitude * Math.PI / 180
  return new THREE.Vector3(Math.cos(lat) * Math.cos(lon), Math.sin(lat), -Math.cos(lat) * Math.sin(lon)).multiplyScalar(radius)
}

test('flight geometry connects supplied endpoints and clears the raised China terrain', () => {
  const curve = new BusinessFlightCurve(from, to, 650)
  assert.ok(curve.getPoint(0).distanceTo(geographicPoint(from, 660)) < 1e-8)
  assert.ok(curve.getPoint(1).distanceTo(geographicPoint(to, 660)) < 1e-8)
  assert.ok(curve.getPoint(.5).length() > 718, 'the middle of the flight must stand clearly above the province surface')
  for (let t = 0; t <= 1; t += .05) assert.ok(curve.getPoint(t).length() >= 659.999999)
})

test('every route travels source to destination in three to five seconds and repeats', () => {
  for (let routeIndex = 0; routeIndex < 50; routeIndex++) {
    const cycle = flightCycle(routeIndex)
    assert.ok(cycle.durationSeconds >= 3 && cycle.durationSeconds <= 5)
    const start = flightProgress(0, cycle, 0)
    const later = flightProgress(cycle.durationSeconds / 4, cycle, 0)
    assert.ok(Math.abs((later - start + 1) % 1 - .25) < 1e-9)
    assert.ok(Math.abs(flightProgress(cycle.durationSeconds, cycle, 0) - start) < 1e-9)
  }
})

test('two comet packets remain separated along the same real route', () => {
  const cycle = flightCycle(3)
  const first = flightProgress(1.25, cycle, 0), second = flightProgress(1.25, cycle, 1)
  assert.equal(FLIGHT_STYLE.packetsPerRoute, 2)
  assert.ok(Math.abs((second - first + 1) % 1 - .5) < 1e-9)
})

test('a new comet tail fades at its source instead of wrapping to the destination', () => {
  for (let index = 0; index < FLIGHT_STYLE.tailSamples; index++) {
    const sample = flightTailSample(.025, index)
    assert.ok(sample.progress >= 0 && sample.progress <= .025)
    if (index > 5) assert.equal(sample.strength, 0)
  }
  assert.equal(flightTailSample(0, 0).strength, 1)
  assert.equal(flightTailSample(0, 1).strength, 0)
})

test('comet brightness tapers continuously behind the moving head', () => {
  const samples = Array.from({ length: FLIGHT_STYLE.tailSamples }, (_, index) => flightTailSample(.7, index))
  for (let index = 1; index < samples.length; index++) {
    assert.ok(samples[index].progress < samples[index - 1].progress)
    assert.ok(samples[index].strength < samples[index - 1].strength)
  }
  assert.equal(samples.at(-1).strength, 0)
})
