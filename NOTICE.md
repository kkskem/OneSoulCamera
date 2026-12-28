# 来源、权属与反馈

一个魂儿相机是非官方粉丝项目，旨在方便个人日常打卡。原创应用代码以 MIT 许可证发布。角色名称、角色形象、直播画面、图标所依据的设计及第三方组件的权利归相应权利人。代码许可不授予角色、商标、素材或肖像的额外使用权。

## 角色与图标

- [65 张合影素材逐项来源](sources.csv) 包含成员、动作、尺寸、动态链接或视频时间点。其中 58 张来自动态及视频封面，6 张来自 [AsoulTappo](https://github.com/Asasfans-Next/AsoulTappo) 的本地小卡视频静帧，另有 1 张为早期项目沿用的乃琳「夏日冰淇淋」。原始出处尚未补齐的条目欢迎提供线索。对原画面做了分割、裁切、透明边缘清理及部分清晰度处理。
- v1.4.0 增加 18 张单人素材和 4 张多人素材。v1.4.2 已将「紫裙猫耳」从贝拉更正为乃琳，单人素材按角色计为乃琳 7 张、嘉然 6 张、贝拉 5 张。来源表保留原动态链接和原文件路径。这 22 张以动态原图或视频封面为参考，使用 ImageGen 辅助去背景、增强清晰度。细节可能与直播原帧不同，合影为单一图层。角色素材的权利归原权利人所有。
- v1.3.0 新增的 15 张均来自心宜、思诺的公开动态。心宜和思诺各 7 张单人素材，另有 1 张双人素材。其中 3 张沿用原图透明通道并裁去空白，其余 12 张从原图提取并清理边缘。出处和处理方式见上表。
- 30 张 Q 版素材使用五位成员的基础形象和动作参考，通过图像生成工具辅助制作。角色、粉丝形象及美术设定的相关权利仍归原权利人。界面图标为同人设计，心宜与思诺的参考包括[心宜动态](https://www.bilibili.com/opus/1271909381699534873)和[思诺动态](https://www.bilibili.com/opus/1273481743416950789)。
- 素材随免费同人应用提供。公开再利用或单独分发前，请自行确认权利和许可。项目不代表相关成员、团队或平台。请勿将合成图冒充真实合照或官方宣传。
- 权利人可通过 [Issues](https://github.com/kkskem/OneSoulCamera/issues) 提供素材编号、涉及版本和权利说明，我们会核查并按需修正或移除。请勿在公开区提交证件、联系方式、私人照片等敏感信息。

## 完整版附带的模型和运行库

下列许可文件随完整版安装包一并分发。可使用 ZIP 阅读器打开 APK 查看，也可运行 prepare.py --edition full 取出。轻量版不含这三项。

| 组件 | 用途 | 许可文件与模型说明 |
| --- | --- | --- |
| [Depth Anything V2 Small](https://huggingface.co/depth-anything/Depth-Anything-V2-Small) | 单张画面相对深度估计 | Apache-2.0，assets/depth/LICENSE-Depth-Anything-V2.txt 和 MODEL-CARD.md |
| [MobileSAM](https://github.com/ChaoningZhang/MobileSAM) | 手动点选物品，使用 Comet3D 导出的 ONNX 编码器与解码器 | Apache-2.0，assets/segment/LICENSE-MobileSAM.txt 和 MODEL-CARD.md |
| [ONNX Runtime Android](https://github.com/microsoft/onnxruntime) 1.22.0 | 本机模型推理 | MIT，assets/depth/LICENSE-ONNX-Runtime.txt 和 ThirdPartyNotices-ONNX-Runtime.txt |
