# Contributing

This independent project is early alpha. Small, focused, reproducible improvements are preferred over large speculative changes.

1. Read the module's README, existing limitations and current [feature coverage](docs/FEATURE-MATRIX.md). Check for an existing issue before opening another.
2. Use the pinned toolchain and follow [Getting started](docs/GETTING-STARTED.md). Work on a dedicated branch and do not change unrelated packages.
3. Before proposing a fix, demonstrate a failure with synthetic fixtures. Add a regression test at the correct layer. Run the affected test, and where appropriate the unified host, Blood VM, Java/Android compile and release checks.
4. Distinguish host tests from actual Android device verification. For device bugs, describe the test scenario, ABI/API class and actual result without personal files, identifiers or private logs. If a physical step was skipped, say so.
5. Explicitly document new permissions, exported components, data handling, lifecycle and cancellation. Keep default access limited, refuse unsafe inputs, and require real user action for sensitive operations. No bypasses, silent uploads or credential exposure.
6. Never commit or publish signing keys, passwords, private records, raw device logs, local machine paths, generated caches, toolchain binaries or personal configuration. Prefer source and reproducible instructions.
7. Preserve upstream notices and check licenses before adding source/dependencies. Contributions should be compatible with the repository MIT license. Do not imply security, performance, compatibility or production guarantees not established by the evidence.

A good PR description states the problem, the specific fix, how to reproduce/test it, and remaining limitations. A passing host test alone does not turn a skipped physical acceptance check into a pass.

For disclosure of a security-sensitive bug, do not include exploit details or private data in public issue logs; use GitHub's private vulnerability reporting if enabled, or first request a private reporting route.
