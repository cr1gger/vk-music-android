package local.vkprototype.vkweb

import local.vkprototype.data.EQUALIZER_BANDS
import local.vkprototype.data.EqualizerSettings

/**
 * VK plays MSE audio (`blob:` source) from an AUDIO element outside the DOM, so the element is captured in
 * `play()` and routed through Web Audio filters. Media from other origins would be silenced by CORS and is skipped.
 */
internal fun equalizerScript(settings: EqualizerSettings): String = """
    (() => {
        const eq = window.vkAndroidEq ??= {};
        eq.enabled = ${settings.enabled};
        eq.gains = ${settings.gains.joinToString(",", "[", "]")};
        eq.apply ??= el => {
            eq.element = el;
            if (!el.vkAndroidEq) {
                if (!eq.enabled || !String(el.currentSrc || el.src || '').startsWith('blob:')) return;
                const context = eq.context ??= new AudioContext();
                context.onstatechange ??= () => {
                    if (context.state === 'suspended' && eq.element && !eq.element.paused) context.resume().catch(() => {});
                };
                const filters = ${EQUALIZER_BANDS.joinToString(",", "[", "]")}.map((frequency, i, all) => {
                    const filter = context.createBiquadFilter();
                    filter.type = i === 0 ? 'lowshelf' : i === all.length - 1 ? 'highshelf' : 'peaking';
                    filter.frequency.value = frequency;
                    return filter;
                });
                context.createMediaElementSource(el).connect(filters[0]);
                filters.reduce((from, to) => { from.connect(to); return to; }).connect(context.destination);
                el.vkAndroidEq = filters;
            }
            if (eq.context.state !== 'running') eq.context.resume().catch(() => {});
            el.vkAndroidEq.forEach((filter, i) => { filter.gain.value = eq.enabled ? eq.gains[i] : 0; });
        };
        if (!eq.hooked) {
            eq.hooked = true;
            const play = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function () {
                try { eq.apply(this); } catch (_) {}
                return play.apply(this, arguments);
            };
        }
        // The snapshot hook may already know the element when the equalizer is enabled mid-track.
        const current = eq.element || window.vkAndroidMedia;
        try { if (current) eq.apply(current); } catch (_) {}
        return true;
    })()
""".trimIndent()
