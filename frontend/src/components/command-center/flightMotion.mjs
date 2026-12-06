import * as THREE from 'three'

export const FLIGHT_STYLE = Object.freeze({
  coreRadius: 1.65,
  contrastRadius: 2.7,
  glowRadius: 5.8,
  packetsPerRoute: 2,
  tailSamples: 28,
  tailFraction: .18,
})

const direction = point => {
  const longitude = +point.longitude * Math.PI / 180, latitude = +point.latitude * Math.PI / 180
  return new THREE.Vector3(Math.cos(latitude) * Math.cos(longitude), Math.sin(latitude), -Math.cos(latitude) * Math.sin(longitude))
}

export class BusinessFlightCurve extends THREE.Curve {
  constructor(from, to, surfaceRadius = 650) {
    super()
    this.from = direction(from)
    this.to = direction(to)
    this.radius = surfaceRadius + 10
    this.height = THREE.MathUtils.clamp(45 + this.from.distanceTo(this.to) * surfaceRadius * .26, 58, 138)
  }
  getPoint(t, out = new THREE.Vector3()) {
    return out.copy(this.from).lerp(this.to, t).normalize().multiplyScalar(this.radius + Math.sin(t * Math.PI) * this.height)
  }
}

export function flightCycle(routeIndex) {
  return { durationSeconds: 3.6 + routeIndex % 5 * .24, phase: routeIndex * .1618 % 1 }
}

export function flightProgress(elapsedSeconds, cycle, packetIndex) {
  const progress = elapsedSeconds / cycle.durationSeconds + cycle.phase + packetIndex / FLIGHT_STYLE.packetsPerRoute
  return (progress % 1 + 1) % 1
}

export function flightTailSample(progress, sampleIndex) {
  const fraction = sampleIndex / (FLIGHT_STYLE.tailSamples - 1)
  const position = progress - fraction * FLIGHT_STYLE.tailFraction
  return { progress: Math.max(0, position), strength: position >= 0 ? (1 - fraction) ** 1.6 : 0 }
}
