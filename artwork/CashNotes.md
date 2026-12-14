# 人民币模拟纸币

图集由内置 imagegen 生成，以用户提供的两张记账界面截图为构图与配色参考。画面只作金额示意。原图为 1254 × 1254 像素，按原尺寸转存为质量 96 的 JPEG。左下保留浅色留白，供应用绘制固定模拟编号。

纸币图案依次为第一排 100 元、50 元，第二排 20 元、10 元，第三排 5 元、1 元。应用目前使用 100、50、20、10、5 元五款纸币。1 元在金额中按硬币显示。

## 生成提示词

```text
Use case: illustration-story. One SQUARE 1:1 sprite atlas of six original simplified virtual money illustrations from a Chinese personal bookkeeping app, to be consumed by small phone UI. Photos 1 & 2 are references for the handheld app's illustration style, composition and portrait. Refer to the illustrated front-facing 100, 5 and 1 note icons only. Forget the phone, screens and the background! Make a clean PERFECTLY SQUARE, width = height, 1536 x 1536 sprite sheet. There are TWO equal columns of horizontal bills by THREE equal rows. Pure white gutters. Each bill needs to be long and slim, about 2.1 times as wide as its height, occupying 48% image width by 23% image height. All six equally large. No perspectives, no rotation or shadow. Separate single faces, never overlapping, front-on horizontal rectangular with all four corners visible, no bevel.
The only objects are clean paper sample tokens for the simulated wallet, each with the same luminous soft engraved portrait on the right as in the reference, a subtle decorative backdrop of delicate ink scrolls and softly shaded flower medallion in the design style of the app. Keep the ample off-white left quarter blank as in the references apart from a small emblem near the top left corner. NO serial text ANYWHERE on ANY note, no authentication features, no microtext, only the following large words on each. “中国人民银行” exactly across the upper band. The floral vertical ornament in the center-left (40% across) with metallic number, Chinese denomination characters just beneath it overlapping overlapping a stylized peony or lotus. Matching small face value near upper right. No other text.
Top left “100” and “壹佰圆”, soft rose pink, carmine engraved bust, gold number and pink-orange peony. Top right “50” and “伍拾圆”, pale jade green, teal engraving, green and gold number. Middle left “20” and “贰拾圆”, warm brown and light peach. Middle right “10” and “拾圆”, sky blue and midnight blue ink. Lower left “5” and “伍圆”, plum-purple portrait on soft beige with a muted jade ornamental vertical band and mauve flower and metallic olive number. Lower right “1” and “壹圆”, moss-green ink on soft yellow-green and delicate turquoise lotus. Each one must look beautifully illustrated like the 100 and 5 in the original digital wallet. No UI, no annotation, no coins.
```

## 调整百元插画的提示词

```text
Use case: precise-object-edit. Image 1 is the square sprite atlas of simplified nonnegotiable virtual money icons for a digital bookkeeping app. Image 2 is a supporting reference only, the screenshot shows the desired color and illustration style of the pink 100 icon. Keep the original SQUARE canvas and spacing, two columns, three rows. Edit only the top left pink 100 illustration on the square sprite sheet. Leave all five other illustrations pixel-identical and in place.
For that pink icon only, adjust the little red 100 at the upper right so it is ROTATED 90 DEGREES COUNTERCLOCKWISE, reading from bottom to top up the far right edge as in the screenshot. The big gold 100 above the central flower stays upright. Refine the expression and the soft rose-red engraved portrait of Mao to capture the angle, softer shading and gentle smile on the digital illustration in image 2. Maintain the pale airy pink field, fine gold-pink printed swirls, floral rosette and Chinese lettering. Leave the entire bottom-left quarter blank ivory paper. Do not add any serials, codes, authentication features, UI, decoration outside the icons, or other text. No resizing, no tilting of the note itself.
```
