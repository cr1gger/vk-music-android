package local.vkprototype.vkweb

import org.json.JSONObject

internal fun collectionActionScript(source: MusicSource, query: String, row: MusicRow) = musicScript("""
    if (source !== '${source.name}' || query !== ${JSONObject.quote(query)}) return false;
    const el = modernList ? nodes.find(node => identify(node) === ${JSONObject.quote(row.key)}) :
        nodes[${row.index}];
    if (!el || identify(el, ${row.index}) !== ${JSONObject.quote(row.key)} ||
        titleOf(el) !== ${JSONObject.quote(row.title)} || artistOf(el) !== ${JSONObject.quote(row.artist)}) return false;
    $collectionMenuHelpers
    window.vkAndroidCollectionAction = 'pending';
    (async () => {
        while (window.vkAndroidSearchProbe && current()) await delay(50);
        if (!current()) return false;
        if (modernList) {
            const model = modernTrackModel(el);
            const saved = source !== 'COLLECTION';
            if (!model?.like) return false;
            const action = await searchMenu();
            if (!action) return false;
            if (action.saved === saved) return saved;
            if (!click(action.button)) return false;
            for (let i = 0; i < 30 && page === location.href; i++) {
                await delay(120);
                if (model.like.isActive === saved && !model.like.isPending) return true;
            }
            return false;
        }
        if (source === 'SEARCH') {
            await waitFor(() => !select(menus).some(shown));
            const action = await searchMenu();
            if (!action) return false;
            if (!action.saved && !click(action.button)) return false;
            for (let i = 0; i < 10 && current(); i++) {
                if (!action.saved) await delay(450);
                const updated = action.saved ? action :
                    findSearchAction() ?? await searchMenu();
                if (updated?.saved) {
                    searchMembership.set(el, true);
                    return true;
                }
            }
            return false;
        }
        const deleting = source === 'COLLECTION';
        const mark = deleting ? 'ai_deleted' : 'ai_added';
        if (el.classList.contains(mark)) return !deleting;
        const direct = el.querySelector(deleting ? '.ai_del' : '.ai_add');
        let button = enabled(direct) ? direct : null;
        if (!button && click(el.querySelector('.ai_menu_toggle_button'))) {
            const task = deleting ? 'Delete' : 'Add';
            button = await waitFor(() => {
                const menu = document.getElementById('ai_menu_' + el.dataset.id);
                const legacy = menu?.querySelector(deleting ? '.ai_del' : '.ai_add');
                return enabled(legacy) ? legacy :
                    select('[data-task-click="AudioMoreMenu/' + task + '"]').find(item =>
                        item.dataset.fullId === el.dataset.id && enabled(item));
            });
        }
        if (!current() || !enabled(button) || el.classList.contains(mark)) return false;
        if (deleting && button.matches('.ai_del')) {
            if (typeof window.audioplayer?.del !== 'function') return false;
            window.audioplayer.del(el.dataset.id, null, button);
        } else if (!click(button)) return false;
        if (!await waitFor(() => el.classList.contains(mark))) return false;
        return !!await waitFor(() => !button.disabled && !el.classList.contains('ai_ajax') &&
            el.classList.contains(mark), 100);
    })().then(success => {
        if (modernList || source === 'SEARCH') closeSearchMenu();
        else if (current()) window.ContextMenu?.close?.();
        window.vkAndroidCollectionAction = success ? 'success' : 'failure';
    }).catch(() => { window.vkAndroidCollectionAction = 'failure'; });
    return true;
""")

internal fun searchMembershipScript(query: String, limit: Int) = musicScript("""
    if (modernList || source !== 'SEARCH' || query !== ${JSONObject.quote(query)} ||
        window.vkAndroidSearchProbe || window.vkAndroidCollectionAction === 'pending') return false;
    const el = nodes.slice(0, $limit).find(el => !searchMembership.has(el));
    if (!el) return false;
    $collectionMenuHelpers
    window.vkAndroidSearchProbe = true;
    searchMenu().then(action => searchMembership.set(el, action?.saved ?? null))
        .finally(async () => {
            closeSearchMenu();
            await waitFor(() => !select(menus).some(shown), 8);
            window.vkAndroidSearchProbe = false;
        });
    return true;
""")

private val collectionMenuHelpers = """
    const page = location.href;
    const current = () => page === location.href && el.isConnected;
    const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
    const waitFor = async (read, attempts = 20) => {
        for (let i = 0; i < attempts && current(); i++) {
            const result = read();
            if (result) return result;
            await delay(80);
        }
        return null;
    };
    const menus = '[data-testid="MusicTrackActionSheet"],.vkuiActionSheet__host';
    const findSearchAction = () => {
        if (!openedSearchMenu) return null;
        for (const menu of select(menus).filter(shown)) {
            const button = [...menu.querySelectorAll('[data-testid="ToggleMyMusic"],.vkuiActionSheetItem__host')]
                .find(item => enabled(item) && /^(добавить|удалить)(?:\s|$)/i.test(clean(item)));
            if (button) return {button, saved: /^удалить(?:\s|$)/i.test(clean(button))};
        }
        return null;
    };
    let openedSearchMenu = false;
    const searchMenu = async () => {
        if (!current() || select(menus).some(shown)) return null;
        const button = el.querySelector('[data-testid="MusicTrackCell_Menu"],.vkuiIcon--more_vertical_24,.vkuiIcon--more_horizontal_20');
        if (!enabled(button)) return null;
        button.dispatchEvent(new MouseEvent('click', {bubbles:true, cancelable:true, view:window}));
        openedSearchMenu = true;
        return await waitFor(findSearchAction, 10);
    };
    const closeSearchMenu = () => {
        if (!openedSearchMenu || page !== location.href || !select(menus).some(shown)) return;
        document.activeElement?.dispatchEvent(new KeyboardEvent('keydown', {key:'Escape', bubbles:true}));
        const overlay = select('.vkuiPopoutWrapper__overlay,.vkuiModalRoot__mask').find(shown);
        if (overlay) click(overlay);
    };
""".trimIndent()
