from pathlib import Path
import shutil
import sys
project=Path(sys.argv[1])
root=project/"app/src/main/java"
base=root/"com/vicino"
dest=root/"com/mdovideo/fluid/FluidViews.kt"
dest.parent.mkdir(parents=True,exist_ok=True)
shutil.copyfile(Path(__file__).resolve().parents[1]/"design-system/FluidViews.kt",dest)

def rep(s,a,b):
    if s.count(a)!=1:
        raise SystemExit(f"Fluid anchor mismatch ({s.count(a)}): {a[:90]}")
    return s.replace(a,b)

p=base/"Ui.kt"
s=p.read_text()
s=rep(s,"package com.vicino\n","package com.vicino\n\nimport com.mdovideo.fluid.FluidViews\n")
s=rep(s,"""    val big = dp(24).toFloat()
    val small = dp(6).toFloat()
    val t = if (first) big else small
    val b = if (last) big else small
    val g = GradientDrawable()
    g.setColor(color)
    g.cornerRadii = floatArrayOf(t, t, t, t, b, b, b, b)
    return g""","""    val col = colors()
    val big = dp(20).toFloat()
    val small = dp(8).toFloat()
    val t = if (first) big else small
    val b = if (last) big else small
    return FluidViews.panel(this,color,col.surface,col.primary,col.onSurface,20).apply {
        cornerRadii = floatArrayOf(t,t,t,t,b,b,b,b)
    }""")
p.write_text(s)

p=base/"MainActivity.kt"
s=p.read_text()
s=rep(s,"package com.vicino\n","package com.vicino\n\nimport com.mdovideo.fluid.FluidViews\n")
s=rep(s,'            text = "Vicino"\n            setPadding(ctx.dp(8), 0, ctx.dp(8), 0)','            text = "Vicino"\n            setTypeface(typeface, android.graphics.Typeface.BOLD)\n            setPadding(ctx.dp(4), 0, ctx.dp(4), 0)')
s=rep(s,"""        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(8))
        }""","""        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(12))
            background = FluidViews.panel(ctx,col.cardBg,col.surface,col.primary,col.onSurface,24,true)
        }""")
s=rep(s,"""            radius = ctx.dp(28).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(col.cardBg)
            addView(inner)""","""            radius = ctx.dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(col.cardBg)
            addView(inner)""")
s=rep(s,"setPadding(dp(16), dp(24), dp(16), dp(32))","setPadding(dp(16), dp(16), dp(16), dp(24))")
p.write_text(s)

p=base/"DetailActivity.kt"
s=p.read_text()
s=rep(s,"package com.vicino\n","package com.vicino\n\nimport com.mdovideo.fluid.FluidViews\n")
s=rep(s,"        setCardBackgroundColor(col.cardBg)","""        setCardBackgroundColor(col.cardBg)
        content.background = FluidViews.panel(this@DetailActivity,col.cardBg,col.surface,col.primary,col.onSurface,24)""")
p.write_text(s)
print("Vicino: shared Fluid surfaces, radar card, grouped device rows and detail surfaces; scanning untouched")
