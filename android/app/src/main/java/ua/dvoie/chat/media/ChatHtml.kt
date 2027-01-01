package ua.dvoie.chat.media

import ua.dvoie.chat.L
import ua.dvoie.chat.data.LinkPreview
import ua.dvoie.chat.data.Albums
import ua.dvoie.chat.data.Msg
import ua.dvoie.chat.push.Notifier
import ua.dvoie.chat.ui.RichText
import ua.dvoie.chat.ui.durText
import ua.dvoie.chat.ui.fmtDate
import ua.dvoie.chat.ui.isEmojiOnly
import ua.dvoie.chat.ui.timeOf
import java.io.Writer
import java.net.URLEncoder

/**
 * «Чат.html» для збереженого чату (ChatExport): стрічка як у застосунку — бульбашки, цитати, реакції, галочки, програвачі.
 * Один самодостатній файл: без інтернету й сторонніх бібліотек; медіа — відносні посилання на сусідні папки.
 * Усе, що написали люди, екранується ([esc]) — текст повідомлення не може стати розміткою чи скриптом.
 */
object ChatHtml {
    /** Кольори поточного стилю застосунку, вже у вигляді CSS. */
    class Theme(val dark: Boolean, val bg: List<String>, val header: String, val onHeader: String, val out: List<String>, val textOut: String,
                val metaOut: String, val bubbleIn: String, val text: String, val meta: String, val accent: String, val accentOut: String, val chip: String, val quote: String)

    fun esc(s: String): String = buildString(s.length + 16) {
        for (ch in s) when (ch) { '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(ch) }
    }

    internal fun url(path: String) = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    internal fun mapUrl(text: String?): String? {
        val p = text?.split(",") ?: return null
        val la = p.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null
        val lo = p.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return null
        return "https://www.google.com/maps/search/?api=1&query=$la,$lo"
    }

    private fun day(ts: Long) = fmtDate("d MMMM yyyy", ts)

    fun write(w: Writer, title: String, photo: String?, group: Boolean, names: Map<String, String>, msgs: List<Msg>, all: Map<String, Msg>,
              refs: Map<String, ChatExport.Ref>, t: Theme) {
        val span = if (msgs.isEmpty()) "" else listOf(day(msgs.first().ts), day(msgs.last().ts)).distinct().joinToString(" — ")
        w.write("<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        w.write("<meta name=\"referrer\" content=\"no-referrer\"><title>${esc(title)} — Dvoie</title><style>${css(t)}</style></head><body>")
        w.write("<header>" + (if (photo != null) "<img class=ava src=\"$photo\" alt=\"\">" else "<div class=ava>${esc(initials(title))}</div>") +
            "<div><b>${esc(title)}</b><small>${esc(span)} · ${esc(L("Повідомлень: {0}", msgs.size))}</small></div></header>")
        w.write("<div id=warn>${esc(L("Цей файл розташовано в папці поруч зі сторінкою, до якої браузер телефона не має доступу. Відкрийте його у «Файлах». На комп'ютері скопіюйте всю папку, і файли відкриватимуться з цієї сторінки."))}</div><main>")
        val ids = msgs.mapTo(HashSet()) { it.id }
        // друге й наступні фото альбому — усередині спільного блоку, їхній якір — «m<id>-»
        val inner = HashSet<String>().also { s -> Albums.group(msgs).forEach { run -> run.drop(1).forEach { s += it.id } } }
        var lastDay = ""
        var at = 0
        Albums.group(msgs).forEach { run ->
            val m = run.first(); val i = at; val end = at + run.size - 1; at += run.size
            val d = day(m.ts)
            val newDay = d != lastDay
            if (newDay) { w.write("<div class=day><span>${esc(d)}</span></div>"); lastDay = d }
            if (m.type == "sys") { w.write("<div class=day><span>${esc(m.text ?: "")}</span></div>"); return@forEach }
            val prev = msgs.getOrNull(i - 1); val next = msgs.getOrNull(end + 1)
            fun same(a: Msg?) = a != null && a.fromMe == m.fromMe && a.sender == m.sender && a.type != "sys" && kotlin.math.abs(a.ts - m.ts) <= 5 * 60_000
            bubble(w, m, run, refs, m.replyTo?.let { all[it] }, m.replyTo in ids, m.replyTo in inner, if (group) names else null, title,
                first = newDay || !same(prev), tail = !same(next) || day(next!!.ts) != d)
        }
        w.write("</main><footer>${esc(L("Збережено з Dvoie"))} · ${esc(day(System.currentTimeMillis()))}</footer><div id=box><img alt=\"\"></div><script>$JS</script></body></html>")
    }

    private fun initials(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() }.ifEmpty { "?" }

    /** [run] — саме повідомлення або весь альбом (фото поспіль), тоді [m] — перше з нього. */
    private fun bubble(w: Writer, m: Msg, run: List<Msg>, refs: Map<String, ChatExport.Ref>, reply: Msg?, replyHere: Boolean, replyInner: Boolean, names: Map<String, String>?, peer: String, first: Boolean, tail: Boolean) {
        fun nameOf(x: Msg) = if (x.fromMe) L("Ви") else names?.get(x.sender) ?: (if (names != null) L("Учасник") else peer)
        val ref = refs[m.id]
        val src = ref?.let { url(it.path) }
        val bare = m.type == "sticker" || m.type == "round" || m.type == "gif" || (m.type == "text" && reply == null && isEmojiOnly(m.text))
        val media = m.type == "image" || m.type == "video"
        w.write("<div class=\"m ${if (m.fromMe) "o" else "i"}${if (tail) " t" else ""}${if (first) " f" else ""}${if (bare) " bare" else ""}${if (media) " media" else ""}\" id=\"m${esc(m.id)}\">")
        if (names != null && !m.fromMe && first) w.write("<div class=who style=\"color:hsl(${Math.floorMod((m.sender ?: "").hashCode(), 360)} 60% 58%)\">${esc(nameOf(m))}</div>")
        w.write("<div class=b>")
        if (m.fwd) w.write("<div class=fwd>${esc(L("Переслано"))}</div>")
        // на одноразове й запечатане відповідь видно, а вміст — ні
        if (reply != null && !reply.deleted) w.write((if (replyHere) "<a class=q href=\"#m${esc(reply.id)}${if (replyInner) "-" else ""}\">" else "<div class=q>") +
            "<b>${esc(nameOf(reply))}</b><span>${esc(Notifier.preview(reply))}</span>" + (if (replyHere) "</a>" else "</div>"))
        val gone = "<div class=gone>${esc(Notifier.preview(m.copy(text = null)))}<small>${esc(L("файлу немає на телефоні"))}</small></div>"
        val ratio = if (m.width > 0 && m.height > 0) " style=\"aspect-ratio:${m.width}/${m.height}\"" else ""
        val poster = m.thumb?.takeIf { it.matches(B64) }?.let { " poster=\"data:image/jpeg;base64,$it\"" } ?: ""
        if (run.size > 1) {
            w.write("<div class=alb>")
            Albums.layout(run.map { Albums.ratio(it) }).forEach { line ->
                w.write("<div class=al style=\"aspect-ratio:${"%.4f".format(java.util.Locale.US, 1f / line.height)}\">")
                line.idx.forEach { k ->
                    val x = run[k]; val r = refs[x.id]; val s = r?.let { url(it.path) }
                    val ps = x.thumb?.takeIf { it.matches(B64) }?.let { " poster=\"data:image/jpeg;base64,$it\"" } ?: ""
                    val e = listOfNotNull(x.reactionPeer, x.reactionMine).distinct().joinToString("")
                    w.write("<div class=c id=\"m${esc(x.id)}-\" style=\"flex:${"%.3f".format(java.util.Locale.US, Albums.ratio(x))}\">" + when {
                        s == null -> "<div class=gone>${esc(Notifier.preview(x))}<small>${esc(L("файлу немає на телефоні"))}</small></div>"
                        x.type == "image" -> "<a class=ph href=\"$s\"><img loading=lazy src=\"${r.preview ?: s}\" alt=\"\"></a>"
                        else -> "<video controls preload=none$ps src=\"$s\"></video>"
                    } + (if (e.isEmpty()) "" else "<em>${esc(e)}</em>") + "</div>")
                }
                w.write("</div>")
            }
            w.write("</div>")
        } else when (m.type) {
            "image" -> w.write(if (src == null) gone else "<a class=ph href=\"$src\"><img loading=lazy$ratio src=\"${ref.preview ?: src}\" alt=\"\"></a>")
            "video" -> w.write(if (src == null) gone else "<video controls preload=none$ratio$poster src=\"$src\"></video>")
            "round" -> w.write(if (src == null) gone else "<div class=rw><video class=round playsinline preload=none$poster src=\"$src\"></video></div>")
            "voice" -> w.write(if (src == null) gone else voice(m, ref.data ?: src))
            "file" -> w.write(if (src == null) gone else "<a class=file href=\"$src\" target=_blank><i>${esc((m.fileName ?: "").substringAfterLast('.', "").take(4).uppercase().ifEmpty { "•" })}</i>" +
                "<span><b>${esc(m.fileName ?: L("Файл"))}</b><small>${ua.dvoie.chat.ui.sizeText(m.fileSize)}</small></span></a>")
            "sticker", "gif" -> {
                val remote = m.remotePath?.takeIf { it.startsWith("https://") }
                val pic = src?.takeIf { !ref.path.endsWith(".json") } ?: remote
                w.write(if (pic != null) "<img class=st loading=lazy src=\"${esc(pic)}\" alt=\"\">" else "<div class=gone>${esc(L("Стікер"))}</div>")
            }
            "location" -> mapUrl(m.text)?.let { w.write("<a class=file href=\"${esc(it)}\" target=_blank rel=noopener><i>📍</i><span><b>${esc(L("Геопозиція"))}</b><small>${esc(m.text ?: "")}</small></span></a>") }
            "live", "call" -> w.write("<div class=tx>${esc(Notifier.preview(m))}</div>")
        }
        if (m.type !in setOf("call", "location", "live", "sticker", "gif") && !m.text.isNullOrEmpty()) w.write("<div class=tx>${RichText.html(m.text)}</div>")
        m.transcript?.takeIf { it.isNotBlank() }?.let { w.write("<div class=\"tx tr\">${esc(it)}</div>") }
        LinkPreview.parse(m.preview)?.takeIf { it.url.startsWith("http") }?.let {
            w.write("<a class=card href=\"${esc(it.url)}\" target=_blank rel=noopener><small>${esc(it.site)}</small><b>${esc(it.title)}</b><span>${esc(it.desc)}</span></a>")
        }
        w.write("<div class=meta>${if (m.edited) esc(L("ред.")) + " " else ""}${timeOf(run.last().ts)}${if (!m.fromMe) "" else when (run.minOf { it.status }) { -1 -> " !"; 0 -> " 🕓"; 1 -> " ✓"; else -> " ✓✓" }}</div></div>")
        val rx = if (run.size > 1) emptyList() else listOfNotNull(m.reactionPeer, m.reactionMine) + (if (names != null) ua.dvoie.chat.data.Groups.reactions(m.rx).values else emptyList())
        if (rx.isNotEmpty()) w.write("<div class=rx>" + rx.groupingBy { it }.eachCount().entries.joinToString("") { (e, n) -> "<span>${esc(e)}${if (n > 1) " $n" else ""}</span>" } + "</div>")
        w.write("</div>\n")
    }

    private val B64 = Regex("[A-Za-z0-9+/=]+")

    /** Хвиля голосового — як у застосунку: 48 стовпчиків 0..35, дотик перемотує. */
    private fun voice(m: Msg, src: String): String {
        val bars = (m.waveform?.ifEmpty { null } ?: "a".repeat(48)).toList().joinToString("") { c -> "<u style=\"height:${12 + (Character.digit(c, 36).coerceAtLeast(0)) * 88 / 35}%\"></u>" }
        return "<div class=voice data-src=\"$src\"><button>▶</button><div class=w>$bars</div><em>${durText(m.durationMs)}</em></div>"
    }

    private fun css(t: Theme) = """
:root{color-scheme:${if (t.dark) "dark" else "light"}}*{box-sizing:border-box}
body{margin:0;font:16px/1.36 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;color:${t.text};background:linear-gradient(${t.bg.joinToString(",").let { if (t.bg.size > 1) it else "$it,$it" }}) fixed}
a{color:${t.accent}}header{position:sticky;top:0;z-index:3;display:flex;gap:12px;align-items:center;padding:10px 16px;background:${t.header};color:${t.onHeader};box-shadow:0 1px 12px #0003}
header b{display:block;font-size:17px}header small{opacity:.7}.ava{width:42px;height:42px;border-radius:50%;object-fit:cover;display:grid;place-items:center;font-weight:600;color:#fff;background:linear-gradient(135deg,${grad(t.out)})}
main{max-width:760px;margin:0 auto;padding:12px 10px;display:flex;flex-direction:column}footer{text-align:center;opacity:.55;font-size:13px;padding:8px 0 28px}
#warn{display:none;position:sticky;top:62px;z-index:2;max-width:740px;margin:8px auto;padding:10px 14px;border-radius:14px;background:#b3261e;color:#fff;font-size:14px}
.day{text-align:center;margin:12px 0 6px}.day span{display:inline-block;max-width:90%;background:${t.chip};color:#fff;border-radius:20px;padding:4px 12px;font-size:13px}
.m{display:flex;flex-direction:column;align-items:flex-start;margin-top:2px;scroll-margin-top:76px;border-radius:14px}.m.f{margin-top:8px}.o{align-items:flex-end}.m:target .b{outline:2px solid ${t.accent}}
.b{position:relative;max-width:min(82%,440px);padding:7px 10px 5px;border-radius:17px;background:${t.bubbleIn};box-shadow:0 1px 4px #0002;overflow-wrap:anywhere}
.o .b{background:linear-gradient(135deg,${grad(t.out)});color:${t.textOut}}.i.t .b{border-bottom-left-radius:5px}.o.t .b{border-bottom-right-radius:5px}.o .b a{color:${t.accentOut}}
.tx{white-space:pre-wrap}.tr{opacity:.8;font-size:14px;margin-top:4px}.meta{text-align:right;font-size:11.5px;margin-top:2px;color:${t.meta}}.o .meta{color:${t.metaOut}}
.who{font-size:13px;font-weight:600;padding:0 10px 2px}.fwd{font-size:13px;font-style:italic;opacity:.75}
.q{display:block;text-decoration:none;border-left:3px solid ${t.accent};background:${t.accent};background:color-mix(in srgb,${t.accent} 13%,transparent);border-radius:6px;padding:3px 8px;margin-bottom:5px;font-size:14px;color:inherit!important}
.o .q{border-color:${t.accentOut};background:${t.quote}}.q b,.q span{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.media .b{padding:3px}.media .tx,.media .fwd{padding:4px 8px 0}.media .meta{padding:0 8px 3px}.ph{display:block}.ph img,.b video:not(.round){display:block;width:300px;max-width:100%;max-height:480px;object-fit:cover;border-radius:14px;background:#0003}
.alb{display:flex;flex-direction:column;gap:2px;width:380px;max-width:100%;border-radius:14px;overflow:hidden}.al{display:flex;gap:2px;width:100%}.c{position:relative;min-width:0;overflow:hidden;background:#0003}.c .ph{height:100%}.alb .c img,.alb .c video{width:100%;height:100%;max-height:none;border-radius:0}.c em{position:absolute;left:5px;bottom:5px;font-style:normal;background:#0007;border-radius:10px;padding:1px 6px;font-size:14px}
.bare .b{background:none!important;box-shadow:none;color:inherit!important;padding:2px 4px}.bare .tx{font-size:44px;line-height:1.2}.bare .tr{font-size:14px}.bare .meta{color:inherit;opacity:.65}.st{display:block;max-width:200px;max-height:240px;border-radius:12px}
.round{display:block;width:230px;height:230px;border-radius:50%;object-fit:cover;background:#0004;cursor:pointer}
.rw{position:relative;width:230px}.rw::after{content:'▶';position:absolute;inset:88px;display:grid;place-items:center;border-radius:50%;background:#0007;color:#fff;pointer-events:none}.rw.on::after{display:none}
.voice{display:flex;align-items:center;gap:10px;min-width:230px}.voice button{width:42px;height:42px;flex:none;border:0;border-radius:50%;background:${t.accent};color:#fff;font-size:15px;cursor:pointer}.o .voice button{background:#fff;color:${t.out.first()}}
.w{display:flex;align-items:center;gap:1.5px;height:30px;flex:1;cursor:pointer}.w u{flex:1;min-width:1.5px;border-radius:2px;background:currentColor;opacity:.35}.w u.p{opacity:1}.voice em{font-style:normal;font-size:12px;opacity:.75}
.file{display:flex;gap:10px;align-items:center;text-decoration:none;color:inherit!important;min-width:190px}.file i{flex:none;width:44px;height:44px;border-radius:12px;display:grid;place-items:center;font:600 12px system-ui;background:${t.accent};color:#fff}.o .file i{background:#ffffff38}.file b,.file small{display:block}.file small{opacity:.7}
.card{display:block;text-decoration:none;color:inherit!important;border-left:3px solid;padding:2px 8px;margin-top:6px;font-size:14px}.card>*{display:block}.card small{opacity:.7}
.gone{padding:8px 10px;opacity:.75}.gone small{display:block}.rx{display:flex;gap:4px;margin:3px 8px 0}.rx span{background:${t.bubbleIn};border-radius:12px;padding:2px 8px;font-size:14px;box-shadow:0 1px 3px #0003}
.sp{background:currentColor;border-radius:4px;cursor:pointer}.sp.on{background:none}.sp:not(.on) *{visibility:hidden}code{background:#8883;border-radius:4px;padding:0 4px}
#box{display:none;position:fixed;inset:0;z-index:9;background:#000e;align-items:center;justify-content:center;cursor:zoom-out}#box img{max-width:100%;max-height:100%}
@media print{header,#warn{position:static}.b{break-inside:avoid}}"""

    private fun grad(c: List<String>) = if (c.size > 1) c.joinToString(",") else "${c.first()},${c.first()}"

    // Фото — на весь екран (повне з папки; не відкрилось — лишається вбудоване зменшене), кружечок — дотиком, голосове — хвиля.
    private const val JS = """(function(){var D=document,box=D.getElementById('box'),big=box.firstChild,cur=null,warn=function(){D.getElementById('warn').style.display='block'};
D.addEventListener('error',function(e){var t=e.target;if(t===big){if(t.dataset.low&&t.src!==t.dataset.low)t.src=t.dataset.low;return}if(t.tagName==='VIDEO'||(t.tagName==='IMG'&&!t.classList.contains('st')))warn()},true);
function stop(x){if(cur&&cur!==x)cur.pause();cur=x}
function mark(e){var r=e.target.closest('.rw');if(r)r.classList.toggle('on',!e.target.paused&&!e.target.ended)}
D.addEventListener('play',function(e){stop(e.target);mark(e)},true);D.addEventListener('pause',mark,true);D.addEventListener('ended',mark,true);
D.addEventListener('click',function(e){var t=e.target,a=t.closest('.ph');if(a){e.preventDefault();big.dataset.low=a.firstChild.src;big.src=a.href;box.style.display='flex';return}
if(t.closest('#box')){box.style.display='none';big.removeAttribute('src');return}
var s=t.closest('.sp');if(s){s.classList.add('on');return}
if(t.classList.contains('round')){t.paused?t.play().catch(warn):t.pause();return}
var v=t.closest('.voice');if(!v)return;var b=v.querySelector('button'),w=v.querySelector('.w'),u=v._a;
if(!u){u=v._a=new Audio(v.dataset.src);u.onplay=function(){stop(u);b.textContent='❚❚'};u.onpause=u.onended=function(){b.textContent='▶'};u.onerror=warn;
u.ontimeupdate=function(){var k=w.children,n=u.duration?u.currentTime/u.duration*k.length:0;for(var i=0;i<k.length;i++)k[i].classList.toggle('p',i<n)}}
var r=w.getBoundingClientRect();if(t.closest('.w')&&u.duration){u.currentTime=(e.clientX-r.left)/r.width*u.duration;u.play()}else if(u.paused)u.play().catch(warn);else u.pause()});
D.addEventListener('keydown',function(e){if(e.key==='Escape')box.style.display='none'})})();"""
}
