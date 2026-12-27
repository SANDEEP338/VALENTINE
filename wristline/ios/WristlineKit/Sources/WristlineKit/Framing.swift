import Foundation

/// Splits messages into BLE-sized frames. See protocol/PROTOCOL.md.
public enum Framing {
    static let first: UInt8 = 0x80
    static let last: UInt8 = 0x40
    public static let maxMessage = 65536

    /// `maxFrame` is the largest value one write can carry.
    public static func split(_ message: Data, maxFrame: Int) -> [Data] {
        precondition(maxFrame >= 2 && !message.isEmpty && message.count <= maxMessage)
        let bytes = [UInt8](message)
        let room = maxFrame - 1
        let count = (bytes.count + room - 1) / room
        return (0..<count).map { i in
            var header = UInt8(i & 0x3F)
            if i == 0 { header |= first }
            if i == count - 1 { header |= last }
            return Data([header] + bytes[(i * room)..<min((i + 1) * room, bytes.count)])
        }
    }

    public struct Assembler {
        private var buffer = Data()
        private var next: UInt8? // nil: waiting for a first frame

        public init() {}

        /// Returns the whole message once its last frame arrives.
        public mutating func add(_ frame: Data) -> Data? {
            guard let header = frame.first else { return nil }
            if header & Framing.first != 0 {
                buffer = Data()
                next = 0
            }
            guard next == header & 0x3F, buffer.count + frame.count - 1 <= Framing.maxMessage else {
                reset()
                return nil
            }
            buffer.append(frame.dropFirst())
            next = (header + 1) & 0x3F
            guard header & Framing.last != 0 else { return nil }
            defer { reset() }
            return buffer
        }

        public mutating func reset() {
            buffer = Data()
            next = nil
        }
    }
}
