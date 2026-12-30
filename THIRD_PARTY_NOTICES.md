# Third-party notices

Toki uses the following open-source projects. Their respective licenses remain
in effect for their code and binary distributions.

- AndroidX and Jetpack Compose, licensed under the Apache License 2.0.
  <https://github.com/androidx/androidx>
- Kotlin and the Compose compiler plugin, licensed under the Apache License 2.0.
  <https://github.com/JetBrains/kotlin>
- libxposed API and service libraries, licensed under the Apache License 2.0.
  <https://github.com/libxposed/api>
- Gradle Wrapper, licensed under the Apache License 2.0.
  <https://github.com/gradle/gradle>
- Guava, licensed under the Apache License 2.0.
  <https://github.com/google/guava>
- Shizuku API, Provider, AIDL and Shared 13.1.5. Copyright (c) 2021 RikkaW.
  The MIT permission notice and warranty disclaimer in [LICENSE](LICENSE) apply to these libraries.
  <https://github.com/RikkaApps/Shizuku-API>
- dexlib2 (smali), licensed under the BSD 3-Clause License.
  <https://github.com/JesusFreke/smali>
- DexKit 2.0.7, distributed under LGPL-3.0 and Apache-2.0 as declared in its Maven metadata.
  Source for the unmodified dependency: <https://github.com/LuckyPray/DexKit/tree/2.0.7>.
  License texts: <https://www.gnu.org/licenses/lgpl-3.0.html> and
  <https://www.apache.org/licenses/LICENSE-2.0>.
- FlatBuffers Java, licensed under the Apache License 2.0.
  <https://github.com/google/flatbuffers>
- Rikka cxx 1.2.0 (Android C++ runtime packaging).
  <https://github.com/RikkaW/ndk-cxx>

## LSPatch companion IPC protocol reference

The client-only `org.lsposed.lspatch.IXposedServicePull` AIDL declaration follows the
public package, interface and `boolean requestPush()` signature published by
JingMatrix/LSPatch v1.2. Android generates Toki's client binding from this declaration.
Toki does not bundle a LSPatch manager, patcher, native engine or framework runtime.
No upstream implementation or documentation comments are copied into the declaration.
Protocol reference:
<https://github.com/JingMatrix/LSPatch/blob/v1.2/manager/src/main/aidl/org/lsposed/lspatch/IXposedServicePull.aidl>.

Test-only dependencies include JUnit 4 (Eclipse Public License 1.0),
Robolectric (MIT), AndroidX Compose test libraries (Apache License 2.0),
and JSON-java (public domain). They are not packaged as test frameworks in
the release APK.

Toki is an independent project. Its source code is original work by MeiYongAI
and is licensed under the MIT License; it contains no third-party source code.
The 0.x `com.seepd.toki` module predates the 1.0.0 rewrite. See the changelog
for details.

The Apache License 2.0 text is available at
<https://www.apache.org/licenses/LICENSE-2.0>.
