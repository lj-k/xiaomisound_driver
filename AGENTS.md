# AGENTS.md

## 项目概述
小米音响驱动器 - XiaomiSoundDriver
1. 多源播放：可在APP中播放多种音频源：流媒体、网络收音机、音乐、本地音乐等
2. 多源输出：可通过各种渠道输出音频，并自动扫描：airplay、dlna、小米妙播、蓝牙、本机等
3. 定时播放：可设定时间，自动连接音频源、播放源，并自动播放。

## 开发规则
1. 所有的用户输入完整记录在userinput文件夹，所有用户需求和要求整理记录在需求文档。需求文档版本号从0.0.1开始递增。
2. 创建的任何文件必须标记版本号，版本号从0.01开始。只需要在文档内设置一处版本号。
3. 更新文件时候必须更新文件中存在的所有当前版本号，并更新Changelog文档。
4. 创建任何文件后应当校验和核对一次。
5. 结论必须由推理或参考文档得出。
6. 针对用户问题，应当同时检索本地的文档、代码和网络搜索，来给出更准确的答案。
7. 对于复核中发现的问题，禁止直接在正文中指出上一版本的错误。应在修复正文后，以特别说明的形式来强调错误点和正确点。
8. 写入任何文件之前，应当确认写入内容和目标文件符合要求。
9. 代码或项目开发时候，应同步创建统一的开发说明文档、Changelog文档，开发文档版本号应与项目代码的总版本号保持一致。对代码或项目的任何修改应当同步更新开发文档。
10. 任何代码修改应当及时提交github
11. 积极从gihtub寻找开源解决方案，对开源解决方案进行全面的功能、安全、性能、稳定性评估后可直接调用或借鉴使用。
12. 发版默认直接做完，不要停下来问：单测与assembleRelease通过后，直接创建 GitHub Release、上传 APK、把版本号/APK 大小/SHA-256/Release 链接写入 Changelog，然后推送。只有“删除既有 Release、移动已发布 tag、覆盖他人资产、强制推送”这类破坏性操作才需要先征询。
## 技术栈
- 目标SDK：37 (Android 16)


## 开发流程
APP开发要求

开发应用程序的时候，接到新的用户需求后，都应经历下述完整开发过程：
1. 方案更新：主agent只调度子agent进行开发，禁止直接参与具体开发，保持上下文整洁。派遣子agent依次完成下述任务：
1.1 产品agent保存并更新用户需求，输出产品方案。
1.2. 架构agent，根据用户输入输出架构方案，评审产品方案并输出评审报告。
1.3 开发agent，根据用户输入输出开发方案，评审架构方案并输出评审报告。
1.4 ui和交互agent，根据用户输入输出ui和交互设计方案，评审开发方案并输出评审报告。
1.5 测试agent，根据用户输入输出测试方案，评审架构、开发方案并输出评审报告。
1.6 性能和优化agent，根据用户输入输出性能优化和调优方案，评审架构、开发、交互方案并输出评审报告。
2. 方案复核更新：各agent按顺序依次根据评审报告进行二次复核，批判性采纳后更新方案。
3. 各agent依次根据最新方案进行开发、测试、迭代、优化、提交和release。

测试方案和测试case应保存在github中。

## 签名证书（必读，禁止再说“没有证书”）

证书只存在于 GitHub pre-release，不在仓库文件里。发 Release 前先按本节取回，否则只能出 Debug 包。

| 项 | 值 |
|---|---|
| 仓库 | `lj-k/xiaomisound_driver` |
| Pre-release 标题 | 签名私钥备份（加密）— 0.1.2 |
| Tag | `v0.1.2-keys` |
| 资产 | `XiaomisoundDriver-keystore-0.1.2.tar.enc` |
| 加密 | openssl AES-256-CBC + PBKDF2，20 万次迭代 |
| 密码规则 | `{仓库名}+.{+}+{第一次commit日期 yyyyMMdd}` → 本仓库为 `xiaomisound_driver+.+20261209`（加号是分隔符，不能省） |
| 密钥库 SHA-256 | `b3fe823146e17e6fec1f287270e5a028a922d3c1c19e2d9f8c2ef75bdd264949` |
| 证书 | `CN=XiaomiSoundDriver, OU=Dev, O=XiaomiRadio, L=Beijing, ST=Beijing, C=CN` |

取回与放置（两个文件都在 .gitignore 里，绝不提交）：

```bash
mkdir -p /tmp/keys && cd /tmp/keys
gh release download v0.1.2-keys -R lj-k/xiaomisound_driver -p '*.enc' --clobber
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 \
  -in XiaomisoundDriver-keystore-0.1.2.tar.enc \
  -out keystore-backup.tar \
  -pass pass:'xiaomisound_driver+.+20261209'
tar -xf keystore-backup.tar
sha256sum release-key.jks   # 必须等于上表 SHA-256

# 放置位置（路径由 app/build.gradle.kts 的 file() 决定）
cp signing.properties  <repo>/signing.properties      # 仓库根目录
cp release-key.jks     <repo>/app/release-key.jks     # app 模块目录
```

发版命令：

```bash
export ANDROID_HOME=<sdk 路径> JAVA_HOME=<JDK 17>
./gradlew testDebugUnitTest :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk   # 写入 Changelog
```

注意：
- 仓库里缺少 `third_party/miplayforwindows` 子模块时编译不过，先 `git submodule update --init --depth 1 third_party/miplayforwindows`。
- 证书密码可推导且仓库公开，但仍不得把 `signing.properties` / `release-key.jks` 提交进 git。
- 每次 release 都要在 Changelog 记录 APK 大小、SHA-256 与证书 SHA-256。

每次有小幅度修改都应提交github

