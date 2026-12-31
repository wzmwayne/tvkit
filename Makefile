# TVKit build system
#
#   make help            列出全部目标
#   make                 等价于 make all（native + apk）
#   make apk             仅构建 APK（签名口令从环境/文件/pass/交互获取）
#   make native          构建 tvkeyd、tvsu、tvkit-root.jar
#   make image           把产物同步进系统树并重新打包系统分区 + 完整镜像
#
# 口令处理：脚本不保存口令。优先级：
#   1) 环境变量 TVKIT_KS_PASS
#   2) make 变量 KS_PASS_FILE=<文件>（取第一行）
#   3) ~/.config/tvkit/ks.pass
#   4) pass show tvkit/keystore
#   5) 交互提示（read -s，不回显、不入历史）

SHELL := /bin/bash
.DEFAULT_GOAL := all

ROOT := $(patsubst %/,%,$(dir $(abspath $(lastword $(MAKEFILE_LIST)))))
W := $(abspath $(ROOT)/..)

SDK ?= $(W)/androidsdk
AJ := $(SDK)/platforms/android-34/android.jar
BT ?= $(SDK)/build-tools/34.0.0
D8 ?= $(SDK)/build-tools/36.0.0/d8

BUILD ?= $(ROOT)/build
KS ?= $(BUILD)/tvkit.keystore
KS_ALIAS ?= tvkit
KS_PASS_FILE ?=

ADB ?= adb
SERIAL ?=

BUILD14 ?= $(W)/build14
AML_KITCHEN_BIN ?= $(W)/AmlogicKitchen/bin
MAKE_EXT4FS ?= $(AML_KITCHEN_BIN)/make_ext4fs
PACKER ?= $(W)/amlkit/bin/aml_image_v2_packer_new
SYSTEM_SIZE ?= 2147483648
IMAGE_NAME ?= TVKit_L3A14.img
GENERIC_KL ?= $(BUILD14)/level2/system/system/usr/keylayout/Generic.kl

# 只在 KS_PASS_FILE 指定时注入口令；命令替换在 shell 里执行，不经 make 展开
PASS_PREFIX := $(if $(KS_PASS_FILE),TVKIT_KS_PASS="$$(head -n1 $(KS_PASS_FILE))")
ADB_SER := $(if $(SERIAL),-s $(SERIAL))

.PHONY: help all native apk sign check fingerprint keystore \
        boot-assets keylayout webview-overlay \
        sync-system image-system image pack \
        install install-data flash-system flash-all \
        dist env clean distclean

help:
	@echo "TVKit make 目标："
	@echo "  make all              = native + apk"
	@echo "  make apk              构建 APK（需签名口令）"
	@echo "  make native           构建 tvkeyd / tvsu / tvkit-root.jar"
	@echo "  make keystore         新建签名 keystore（交互输入口令）"
	@echo "  make fingerprint      打印证书 SHA-256（校验是否为同一把钥匙）"
	@echo "  make check            apksigner 校验已构建 APK"
	@echo "  make boot-assets      生成开机 logo 与启动动画"
	@echo "  make keylayout        由 GENERIC_KL 生成 tvkey.kl"
	@echo "  make webview-overlay  构建 WebView 提供者覆盖层"
	@echo "  make sync-system      把产物同步进 BUILD14 系统树"
	@echo "  make image-system     重新生成 system.PARTITION"
	@echo "  make image            同步 + 系统分区 + 完整镜像打包"
	@echo "  make install          adb 安装到 /system（需 adb root）"
	@echo "  make install-data     adb 安装到 /data（不改 /system）"
	@echo "  make flash-system     USB 烧录模式直刷 system"
	@echo "  make flash-all        USB 烧录模式直刷全部分区"
	@echo "  make dist             生成源码包"
	@echo "  make env              打印当前配置"
	@echo "  make clean            清理构建产物（保留 keystore）"
	@echo ""
	@echo "口令：export TVKIT_KS_PASS=... 或 make apk KS_PASS_FILE=~/.config/tvkit/ks.pass"

all: native apk

native:
	@bash build_native.sh

apk:
	@$(PASS_PREFIX) bash build.sh

sign: apk

check:
	@test -f $(BUILD)/TVKit.apk || { echo "先执行 make apk"; exit 1; }
	@$(BT)/apksigner verify --print-certs $(BUILD)/TVKit.apk

fingerprint:
	@test -f $(KS) || { echo "keystore 不存在: $(KS)"; exit 1; }
	@if [ -n "$$TVKIT_KS_PASS" ]; then :; elif [ -n "$(KS_PASS_FILE)" ]; then TVKIT_KS_PASS="$$(head -n1 $(KS_PASS_FILE))"; export TVKIT_KS_PASS; else printf "keystore password: "; read -rs TVKIT_KS_PASS; export TVKIT_KS_PASS; echo; fi; \
	 keytool -list -v -keystore $(KS) -storepass "$$TVKIT_KS_PASS" | grep -E "SHA256:|SHA1:|Alias|别名"

keystore:
	@test -f $(KS) && { echo "已存在: $(KS)"; exit 0; } || true
	@mkdir -p $(BUILD)
	keytool -genkeypair -keystore $(KS) -alias $(KS_ALIAS) -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TVKit, O=TVKit, C=CN"
	@chmod 600 $(KS)

boot-assets:
	@python3 tools/gen_boot_assets.py

keylayout:
	@test -f "$(GENERIC_KL)" || { echo "找不到 Generic.kl: $(GENERIC_KL)"; exit 1; }
	@python3 tools/gen_tvkey_kl.py "$(GENERIC_KL)" sysroot/system/usr/keylayout/tvkey.kl

webview-overlay:
	@$(PASS_PREFIX) bash tools/webview/build_webview_overlay.sh

sync-system:
	@test -d $(BUILD14)/level2/system/system || { echo "BUILD14 不存在: $(BUILD14)"; exit 1; }
	@test -f $(BUILD)/TVKit.apk || { echo "先执行 make apk"; exit 1; }
	install -D -m 0644 $(BUILD)/TVKit.apk      $(BUILD14)/level2/system/system/priv-app/TVKit/TVKit.apk
	install -D -m 0644 $(BUILD)/tvkit-root.jar $(BUILD14)/level2/system/system/framework/tvkit-root.jar
	install -D -m 0755 $(BUILD)/native/tvkeyd  $(BUILD14)/level2/system/system/bin/tvkeyd
	install -D -m 0755 $(BUILD)/native/tvsu    $(BUILD14)/level2/system/system/bin/tvsu
	install -D -m 0755 sysroot/system/bin/tvrootd                         $(BUILD14)/level2/system/system/bin/tvrootd
	install -D -m 0644 sysroot/system/etc/init/tvkit.rc                   $(BUILD14)/level2/system/system/etc/init/tvkit.rc
	install -D -m 0644 sysroot/system/etc/tvkit/keymap.default.json       $(BUILD14)/level2/system/system/etc/tvkit/keymap.default.json
	install -D -m 0644 sysroot/system/etc/permissions/privapp-permissions-tvkit.xml $(BUILD14)/level2/system/system/etc/permissions/privapp-permissions-tvkit.xml
	install -D -m 0644 sysroot/system/usr/keylayout/tvkey.kl              $(BUILD14)/level2/system/system/usr/keylayout/tvkey.kl
	@echo "已同步到 $(BUILD14)/level2/system"

image-system: sync-system
	@test -x "$(MAKE_EXT4FS)" || { echo "缺少 make_ext4fs: $(MAKE_EXT4FS)"; exit 1; }
	@test -d $(BUILD14)/level2/system || { echo "BUILD14 不存在"; exit 1; }
	rm -f $(BUILD14)/level1/system.NEW
	LD_LIBRARY_PATH=$(AML_KITCHEN_BIN) $(MAKE_EXT4FS) -J -L system -T -1 \
	  -S $(BUILD14)/level2/config/system_file_contexts \
	  -C $(BUILD14)/level2/config/system_fs_config \
	  -l $(SYSTEM_SIZE) -a system \
	  $(BUILD14)/level1/system.NEW $(BUILD14)/level2/system
	mv -f $(BUILD14)/level1/system.NEW $(BUILD14)/level1/system.PARTITION
	@ls -lh $(BUILD14)/level1/system.PARTITION

pack: image-system
	@test -x "$(PACKER)" || { echo "缺少打包工具: $(PACKER)"; exit 1; }
	cd $(BUILD14) && $(PACKER) -r level1/image.cfg level1 out/$(IMAGE_NAME)
	$(PACKER) -c $(BUILD14)/out/$(IMAGE_NAME)
	@ls -lh $(BUILD14)/out/$(IMAGE_NAME)

image: pack

install: apk
	@bash tools/install_noflash.sh --mode system $(if $(SERIAL),--serial $(SERIAL))

install-data: apk
	@bash tools/install_noflash.sh --mode data $(if $(SERIAL),--serial $(SERIAL))

flash-system:
	@bash tools/flash_direct.sh system

flash-all:
	@bash tools/flash_direct.sh --all

dist:
	@tar --exclude='./build' --exclude='./.git' --exclude='./.pylib' --exclude='./tools/webview/out' \
	     --exclude='*.keystore' --exclude='*.apk' --exclude='*.jar' --exclude='*.class' \
	     -czf $(W)/tvkit-$(shell date +%Y%m%d).tar.gz -C $(W) tvkit
	@ls -lh $(W)/tvkit-$(shell date +%Y%m%d).tar.gz

env:
	@echo "ROOT          = $(ROOT)"
	@echo "SDK           = $(SDK)"
	@echo "BUILD         = $(BUILD)"
	@echo "KS            = $(KS)"
	@echo "KS_PASS_FILE  = $(if $(KS_PASS_FILE),$(KS_PASS_FILE),(未设置))"
	@echo "TVKIT_KS_PASS = $(if $(TVKIT_KS_PASS),(已设置),(未设置))"
	@echo "BUILD14       = $(BUILD14)"
	@echo "MAKE_EXT4FS   = $(MAKE_EXT4FS)"
	@echo "PACKER        = $(PACKER)"
	@echo "SYSTEM_SIZE   = $(SYSTEM_SIZE)"
	@echo "IMAGE_NAME    = $(IMAGE_NAME)"
	@echo "SERIAL        = $(if $(SERIAL),$(SERIAL),(自动))"
	@echo "GENERIC_KL    = $(GENERIC_KL)"

clean:
	@rm -rf $(BUILD)/gen $(BUILD)/classes $(BUILD)/dex
	@rm -f $(BUILD)/base.apk $(BUILD)/aligned.apk $(BUILD)/res.zip $(BUILD)/sources.txt $(BUILD)/javac.log
	@rm -f $(BUILD)/TVKit.apk $(BUILD)/native/tvkeyd $(BUILD)/native/tvsu $(BUILD)/tvkit-root.jar
	@rm -rf $(BUILD)/rootd
	@echo "已清理构建产物（keystore 保留：$(KS)）"

distclean: clean
	@if [ "$(FORCE)" != "1" ]; then echo "这会删除签名 keystore。确认请执行：make distclean FORCE=1"; exit 1; fi
	rm -f $(KS) $(KS).bak-* $(KS).new.*
	@echo "keystore 已删除"
