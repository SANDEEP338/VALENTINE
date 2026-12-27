import Foundation
import HealthKit
import WristlineKit

/// Copies the watch's samples into Apple Health. Wristline only writes; it never reads.
final class AppleHealth: Sendable {
    enum Problem: Error { case notAllowed }

    private let store = HKHealthStore()
    private let steps = HKQuantityType(.stepCount)
    private let distance = HKQuantityType(.distanceWalkingRunning)
    private let heartRate = HKQuantityType(.heartRate)

    func requestAccess() async throws {
        guard HKHealthStore.isHealthDataAvailable() else { throw HKError(.errorHealthDataUnavailable) }
        try await store.requestAuthorization(toShare: [steps, distance, heartRate], read: [])
    }

    func save(_ samples: [Sample], watchID: String, name: String) async throws {
        let objects = samples.compactMap { s -> HKQuantitySample? in
            let (type, unit): (HKQuantityType, HKUnit) = switch s.kind {
            case .steps: (steps, .count())
            case .distance: (distance, .meter())
            case .hr: (heartRate, .count().unitDivided(by: .minute()))
            }
            guard store.authorizationStatus(for: type) == .sharingAuthorized else { return nil }
            return HKQuantitySample(
                type: type, quantity: HKQuantity(unit: unit, doubleValue: s.value),
                start: Date(timeIntervalSince1970: Double(s.start)), end: Date(timeIntervalSince1970: Double(s.end)),
                device: HKDevice(name: name, manufacturer: nil, model: nil, hardwareVersion: nil, firmwareVersion: nil,
                                 softwareVersion: nil, localIdentifier: watchID, udiDeviceIdentifier: nil),
                // A resent sample replaces itself instead of being counted twice.
                metadata: [HKMetadataKeySyncIdentifier: "wristline-\(watchID)-\(s.id)", HKMetadataKeySyncVersion: 1])
        }
        if objects.isEmpty {
            if !samples.isEmpty { throw Problem.notAllowed }
            return
        }
        try await store.save(objects)
    }
}
