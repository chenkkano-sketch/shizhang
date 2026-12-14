## 真实钱币模式图集

人民币的[纸币图集](../app/src/main/res/raw/cash_cny.jpg)、[硬币图集](../app/src/main/res/raw/cash_cny_coins.jpg)和外币底图分别打包在应用内。图案用于记账界面示意，面额和数量由账本计算。

### 人民币

[纸币绘制说明与提示词](CashNotes.md)和[硬币绘制说明与提示词](CashCoins.md)记录各面额的排列与美术参考。

应用按面额缓存插画，统一绘制虚构编号 `AA0000000000`，前四位 `AA00` 用红色，其余八位用深色。左下角有装饰底纹，百元券右上角的面额竖排。随手势改变的数字光泽和分段竖条仅为屏幕效果。1 元使用硬币。

人民币百元券最多叠放 20 张，较小面额另行叠放。数量栏和无障碍描述依据完整的拆分结果，不受绘制上限影响。

### [外币纸币底图](../app/src/main/res/raw/cash_world.jpg)

Use case: illustration-story. A single SQUARE sprite sheet of exactly TEN horizontal engraved background illustrations for a personal-finance app's digital cash widgets, in a strictly aligned grid of TWO COLUMNS and FIVE ROWS. Each cell a wide rectangular separate ornamented paper vignette, exactly the same dimensions aspect ratio 2.3:1. Narrow plain white gutters. The engraving goes to the edge of each rectangle. Flat, orthographic, straight edges. No shadows. No overlaps. All MUST be strictly monochrome, ivory white paper to graphite black ink, with crisp very detailed fine engraved line art, guilloché rosettes, intricate ornate borders and offset printing textures like authentic intaglio printed banknote backs. These are fictional templates for icons. Absolutely NO text, NO numerals, NO currency symbols, NO portraits or faces, NO letters anywhere. Leave the LEFT THIRD of each rectangle open pale/off-white with extremely faint wavy watermark-style lines across it, for me to typeset later. A different high contrast iconic national landscape or landmark engraved on the RIGHT TWO THIRDS in every cell, crisp premium and very recognizable.
Row 1 left USA Independence Hall, ornate old dollar-style border. Row 1 right European arched stone bridge over a river with stars and contemporary abstract architecture in the distance.
Row 2 left British Westminster parliament and Big Ben. Row 2 right dense Hong Kong harbour skyline with a traditional junk boat.
Row 3 left Taipei 101 between mountains in Taiwan. Row 3 right Japanese mount Fuji with the Great Wave and cherry blossoms.
Row 4 left Korean Gyeongbokgung palace in Seoul. Row 4 right Canadian maple leaves, a lake and the Canadian Rocky Mountains.
Row 5 left Istanbul Bosporus bridge and mosque with minarets. Row 5 right ornate abstract floral guilloche mandala rosette and peonies.
No titles. No decorations outside the ten rectangles. Edge to edge use the square canvas with minimal white margins, 2048x2048 if possible. Each row is only a fifth of the total height.
