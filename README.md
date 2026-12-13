# MESH-LINK

**Encrypted messaging between Android phones over Bluetooth Low Energy, with no internet and no mobile network.**

Each phone acts as a node. A message is broadcast over Bluetooth, and nearby phones pass it on until it reaches the intended recipient.

## Features

- Phone-to-phone messaging without a tower or internet
- Multi-hop relay, up to a limit of 100 hops
- AES-256-GCM encryption, unlocked by the recipient with a shared PIN
- Duplicate filtering, so a phone relays each message only once
- Signal-based relay delay: phones with a weaker signal forward first
- Alert tone and voice readout of unlocked messages
- Foreground service that keeps scanning and relaying in the background
- Live log of radio activity

## How it works

1. The sender enters the recipient's Node ID, a message and a PIN.
2. The app encrypts the message and broadcasts it in a short burst.
3. Other phones relay the packet.
4. The recipient's phone holds the message in a locked vault.
5. The recipient enters the same PIN to read and hear it.

### Packet format

| Field | Size |
|---|---|
| Packet ID | 4 bytes |
| Source Node ID | 1 byte |
| Destination Node ID | 1 byte |
| Next hop | 1 byte |
| Hop count | 1 byte |
| Encrypted payload (nonce, ciphertext, tag) | 28 bytes + message length |

## Requirements

- Android 8.0 (API 26) or later
- Bluetooth Low Energy
- Bluetooth 5 extended advertising, needed to send and relay messages

## Build and run

1. Clone the repository:
   ```bash
   git clone https://github.com/naveenraj0001/MESH-LINK.git
   ```
2. Open the folder in Android Studio (Android SDK 36, JDK 17).
3. Let Gradle sync, then run the app on a physical phone. Emulators are not suitable for testing Bluetooth.

## Usage

1. Turn on Bluetooth, open the app and allow the requested permissions.
2. Give each phone a different **Node ID** and tap **Activate**. Use 1 to 127, as higher IDs currently display incorrectly.
3. On the sender, enter the recipient's Node ID and the message. Type the shared PIN in the **Recipient Key PIN** field, then tap **Encrypt (AES-256) & Burst Transmit**.
4. On the recipient, keep the app open. When the alert arrives, enter the same PIN and tap **Unlock Vault & Speak Aloud**.

## Project structure

All source files are in `app/src/main/java/com/naveen/mesh_link/`.

| File | Purpose |
|---|---|
| `MainActivity.kt` | User interface and permissions |
| `MeshDutyCycleService.kt` | Scanning, transmitting and relaying |
| `MeshPacket.kt` | Packet encoding and decoding |
| `CryptoVault.kt` | Encryption and key derivation |
| `RoutingTable.kt` | Duplicate filtering, routes and relay delay |
| `AlertVoiceManager.kt` | Alert tones and voice readout |
| `MeshAnimator.kt` | Screen animations |

## Known limitations

- Delivery is not guaranteed. There are no retries or acknowledgements.
- Incoming messages are only captured while the app is on screen.
- The vault holds one message; a new one replaces it.
- The default PIN (`1234`) and simple key derivation are not suitable for sensitive information.
- Messages are relayed by flooding; directed routing is not yet implemented.

Do not rely on this app as your only way to get help in an emergency.

## Roadmap

- Send to everyone (broadcast mode)
- Delivery confirmation and retries
- Stronger key derivation
- Receiving messages while the app is in the background

## Team

| Name | Role |
|---|---|
| **Naveen Raj** | Idea and development |
| **Dhivya** | Team member |
| **Kavya** | Team member |

## Copyright

© 2026 Naveen Raj, Dhivya and Kavya. All rights reserved.
