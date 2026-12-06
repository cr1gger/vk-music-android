package local.vkprototype.vkweb

internal enum class VkPlayerCommand {
    PLAY_FIRST, TOGGLE_PLAYBACK, PLAY, PAUSE, PREVIOUS, NEXT, SEEK;

    fun script(percent: Int, canExpand: Boolean): String = playerScript("""
            const click = (el) => {
                if (!enabled(el)) return 'unavailable';
                el.click();
                return 'sent';
            };
            const tapPoint = (el, fraction) => {
                if (!el || el.disabled || el.getAttribute('aria-disabled') === 'true') return 'unavailable';
                const viewport = window.visualViewport;
                const r = el.getBoundingClientRect();
                const x = r.left + fraction * r.width;
                const y = r.top + r.height / 2;
                if (!viewport || !el.contains(document.elementFromPoint(x, y))) return 'unavailable';
                return [(x - viewport.offsetLeft) / viewport.width, (y - viewport.offsetTop) / viewport.height];
            };

            switch ('$name') {
                case 'PLAY_FIRST': {
                    if ($canExpand && click(expanded('handle')) === 'sent') return 'layoutChanged';
                    const button = document.querySelector('.audio_item[data-id] button.ai_play');
                    if (!button) return 'unavailable';
                    button.scrollIntoView({block: 'center', behavior: 'instant'});
                    return tapPoint(button, 0.5);
                }
                case 'TOGGLE_PLAYBACK':
                    return click(expanded('pause') || expanded('play') || collapsed('pause') || collapsed('play'));
                case 'PLAY':
                    return click(control('play'));
                case 'PAUSE':
                    return click(control('pause'));
                case 'PREVIOUS':
                    if ($canExpand && !expanded('prev') && click(collapsed('info')) === 'sent') return 'layoutChanged';
                    return click(expanded('prev'));
                case 'NEXT':
                    return click(expanded('next') || collapsed('next'));
                case 'SEEK': {
                    const bar = expanded('progressBar');
                    if (!bar) {
                        if ($canExpand && click(collapsed('info')) === 'sent') return 'layoutChanged';
                        return 'unavailable';
                    }
                    if (bar.classList.contains('AudioPlayerBottomExpanded__progressBar--disabled')) return 'unavailable';
                    const r = bar.getBoundingClientRect();
                    bar.dispatchEvent(new MouseEvent('click', {
                        bubbles: true, cancelable: true, view: window,
                        clientX: r.left + r.width * ($percent / 100),
                        clientY: r.top + r.height / 2,
                    }));
                    return 'sent';
                }
                default:
                    return 'unavailable';
            }
    """)
}

internal val readPlayerControls = playerScript("""
    const previous = expanded('prev');
    return [enabled(control('play')), enabled(control('pause')),
        previous ? enabled(previous) : enabled(collapsed('info')) && enabled(control('next')), enabled(control('next'))];
""")

private fun playerScript(body: String): String = """
    (() => {
        if (!['https://m.vk.ru', 'https://m.vk.com'].includes(location.origin) ||
            !/^\/audio(?:s-?\d+)?\/?$/.test(location.pathname)) return 'unavailable';
        const visible = (selector) => [...document.querySelectorAll(selector)].find(el => {
            const r = el.getBoundingClientRect();
            return r.width > 0 && r.height > 0 &&
                el.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2));
        });
        const expanded = (part) => visible('.AudioPlayerBottom--expanded .AudioPlayerBottomExpanded__' + part);
        const collapsed = (part) => visible('.AudioPlayerBottom--collapsed .AudioPlayerBottomCollapsed__' + part);
        const control = (part) => expanded(part) || collapsed(part);
        const enabled = (el) => !!el && !el.disabled && el.getAttribute('aria-disabled') !== 'true';
        $body
    })()
""".trimIndent()
