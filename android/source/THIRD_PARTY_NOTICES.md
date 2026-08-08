# Third-party notices

The strict upstream variant in `JumpDetector.detectUpstreamOriginal` and
`JumpDetector.upstreamPressDurationMs` is ported from:

- **wechat_jump_game** by wangshub and contributors
- Source: https://github.com/wangshub/wechat_jump_game
- License: Apache License 2.0

The custom variant also adapts the upstream ideas of selecting bottom piece rows,
restricting board search to the opposite half, and checking pixels below board candidates.
Its multi-row outline center, two-frame confirmation, horizontal-only distance, and safety
limits are local modifications and are not presented as upstream behavior.

Copyright notices and license terms of the upstream project remain applicable to the adapted
portions. A copy of the Apache License 2.0 is available at
https://www.apache.org/licenses/LICENSE-2.0 .

The runtime-selectable boundary-flood variant in
`JumpDetector.detectBurningclFlood` and `JumpDetector.burningclPressDurationMs`
is ported from:

- **wechat_jump_hack** by burningcl
- Source: https://github.com/burningcl/wechat_jump_hack
- License: Apache License 2.0

The port preserves the piece bounding-box, target-color flood, white-center preference,
and `1.390 * 1080 / screenshotWidth` press relationship. A flat Android pixel buffer and
bounded queues replace the original Java AWT image and unbounded desktop queues.

Wireless pairing, direct `adbd` connection, and shell command execution use:

- **Kadb 1.3.0** by Flyfish Xu and contributors
- Source: https://github.com/flyfishxu/Kadb
- License: Apache License 2.0

Kadb's runtime dependencies include Okio, Kotlin coroutines, AndroidX DocumentFile,
HiddenApiBypass, Bouncy Castle, and spake2-java. Their respective notices and license
metadata are preserved in the dependency artifacts. The application connects only to the
device IPv4 address entered from Android's wireless-debugging page and uses its six-digit
pairing flow.
