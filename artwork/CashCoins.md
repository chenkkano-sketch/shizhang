# 人民币模拟硬币

[硬币图集](../app/src/main/res/raw/cash_cny_coins.jpg)用于真实钱币模式的概览和数量栏。图集由内置图像生成工具绘制，保留 1536 × 1024 像素原尺寸，以质量 94 转存为 JPEG。应用取每枚硬币的面额面并裁成圆形，叠放和阴影在界面中绘制。

上排从左至右是 1 元、5 角、1 角，参考[中国人民银行公布的 2019 年版第五套人民币图案，第 8 至 10 页](https://www.pbc.gov.cn/zhengwugongkai/4081330/4406346/4700569/2025112114422661391/2019051016375282591.pdf#page=8)。5 角采用银白色和多边形内缘。

下排从左至右是 5 分、2 分、1 分，参考[《流通中人民币一览表》硬币部分](https://www.dbs.com.cn/iwov-resources/doc/footer/Anti-counterfeiting-N.pdf)中第二套人民币硬分币的麦穗和中文面额。图中年份和纹理仅供界面示意。

## 生成提示词

```text
Use case: illustration-story. Asset type: a SINGLE landscape 3:2 sprite atlas of six realistic embossed-silver Chinese coin icons for the cash amounts in a personal accounting app. Pure flat WHITE background, three equally spaced columns by two equal rows, each cell holds one isolated upright complete round coin, equal diameter about 90% of the cell, generous white gutter between coins. No labels outside, no grid lines. Orthographic directly overhead, precise circles, zero tilt, no side view, NO drop shadows, no overlaps, no pedestal. Shimmering silver metal with fine satin grain, smooth slightly dark fields and crisp bright raised metal numerals with darker relief edges and highlights coming from top left. Clear legible at small scale. Front denomination sides only. All six SILVER, never gold. No flowers.
Top row: modern Chinese 2019-style yuan and jiao fronts, each with a short clean embossed arc of the six Chinese characters “中国人民银行” around the top and small year “2019” below. Huge slightly right-leaning sans-serif Arabic numeral just left of center. Its Chinese unit clearly to the right, tiny pinyin below the unit. Upper left coin “1元” with “YI YUAN” and round inner border with tiny bead dots. Upper middle coin “5角” with “WU JIAO”, silver nickel with an eleven-sided polygon inner rim and circular outer edge. Upper right coin “1角” with “YI JIAO” and plain smooth circular border.
Bottom row: three Chinese fen coin illustrations. Brushed silvery aluminium. On EACH, two arcing raised wheat ears frame the left and right edges, stems crossing at bottom. Only a large upright serif digit in the upper center, a horizontal pair of simplified Chinese characters immediately beneath it, and the year along the bottom rim. Bottom LEFT: “5” and below “伍分” and year “1992”. Bottom MIDDLE: “2” and below “贰分” and year “1992”. Bottom RIGHT: “1” and below “壹分” and year “2018”. No other words on these three. Carefully check 1元 5角 1角 on top, 5 2 1 in that order on bottom. Clean modern metallic UI icons with finely milled rims.
```
