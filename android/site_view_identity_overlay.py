"""Fourth optional wide layout with genuine native Android identity."""
from pathlib import Path
import re

def once(s, old, new):
    if s.count(old) != 1:
        raise ValueError(f"Site-view identity anchor count: {s.count(old)}: {old[:80]}")
    return s.replace(old,new,1)

def apply(root,here=None):
    root=Path(root)
    pkg=root/'app/src/main/java/com/phlox/tvwebbrowser'
    common=root/'app/common/src/main/java/com/phlox/tvwebbrowser'
    enum=common/'webengine/SiteViewSupport.kt'
    s=once(enum.read_text(),'    TABLET(2);','    TABLET(2),\n    DESKTOP_ANDROID(3);')
    s=once(s,' * - [DESKTOP]: as on a desktop computer: a desktop User-Agent and a wide viewport.',
        ' * - [DESKTOP]: as on a desktop computer: a desktop User-Agent and a wide viewport.\n'
        ' * - [DESKTOP_ANDROID]: wide desktop layout with genuine native Android browser identity in Auto.')
    enum.write_text(s)

    ua=pkg/'webengine/webview/SiteViewUserAgent.kt'
    s=ua.read_text()
    s=once(s,'            SiteView.MOBILE -> null','            SiteView.MOBILE, SiteView.DESKTOP_ANDROID -> null')
    s=once(s,'                SiteView.MOBILE -> system','                SiteView.MOBILE, SiteView.DESKTOP_ANDROID -> system')
    ua.write_text(s)

    # Gecko keeps its native Android/mobile identity in the fourth mode, but
    # shares Desktop's viewport policy. Existing modes are untouched.
    gecko=root/'app/gecko/src/main/java/com/phlox/tvwebbrowser/webengine/gecko/GeckoWebEngine.kt'
    gecko.write_text(once(gecko.read_text(),
        'if (view == SiteView.DESKTOP && pageZoomValue == PageZoom.DEFAULT)',
        'if ((view == SiteView.DESKTOP || view == SiteView.DESKTOP_ANDROID) && pageZoomValue == PageZoom.DEFAULT)'))

    main=pkg/'activity/main'
    menu=main/'SiteViews.kt'
    menu.write_text(once(menu.read_text(),
        'listOf(SiteView.DESKTOP, SiteView.TABLET, SiteView.MOBILE)',
        'listOf(SiteView.DESKTOP, SiteView.TABLET, SiteView.MOBILE, SiteView.DESKTOP_ANDROID)'))
    settings=main/'SettingsNavigator.kt'
    s=once(settings.read_text(),'        const val SITE_VIEW_MOBILE_OPTION = 3',
        '        const val SITE_VIEW_MOBILE_OPTION = 3\n        const val SITE_VIEW_DESKTOP_ANDROID_OPTION = 4')
    s=once(s,'listOf(SiteView.DESKTOP, SiteView.TABLET, SiteView.MOBILE)',
        'listOf(SiteView.DESKTOP, SiteView.TABLET, SiteView.MOBILE, SiteView.DESKTOP_ANDROID)')
    s=once(s,'string(R.string.settings_tablet), string(R.string.settings_mobile))',
        'string(R.string.settings_tablet), string(R.string.settings_mobile), string(R.string.settings_desktop_android))')
    settings.write_text(s)

    # Each localized existing array overrides the default resource. Append the
    # fourth value without changing any of the original indices or strings.
    resources=root/'app/src/main/res'
    count=0
    for strings in resources.glob('values*/strings.xml'):
        s=strings.read_text()
        array=re.search(r'<array name="site_views">(.*?)</array>',s,re.S)
        if not array:continue
        if len(re.findall(r'<item>',array.group(1)))!=3:raise ValueError(str(strings))
        old=array.group(0)
        indent=re.search(r'\n( +)</array>',old).group(1)
        new=old.replace('\n'+indent+'</array>', '\n'+indent+'  <item>@string/settings_desktop_android</item>\n'+indent+'</array>')
        strings.write_text(once(s,old,new));count+=1
    if count<2:raise ValueError('Missing site view arrays')
    for folder,label in [('values','Desktop (Android)'),('values-pl','Komputerowy (Android)')]:
        path=resources/folder/'strings.xml'
        s=path.read_text()
        old=re.search(r'(?m)^( +)<string name="settings_desktop">[^<]+</string>',s).group(0)
        path.write_text(once(s,old,old+'\n'+re.match(r' +',old).group(0)+'<string name="settings_desktop_android">'+label+'</string>'))

    test=root/'app/src/test/java/com/phlox/tvwebbrowser'
    settings=test/'activity/main/SettingsNavigatorTest.kt'
    settings.write_text(once(settings.read_text(),
        '        assertEquals(SiteView.TABLET, store.defaultSiteView)\n    }\n\n    @Test\n    fun userAgentFollowsTheSiteViewUntilChosen()',
        '        assertEquals(SiteView.TABLET, store.defaultSiteView)\n'
        '        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_DESKTOP_ANDROID_OPTION)\n'
        '        assertEquals(SiteView.DESKTOP_ANDROID, store.defaultSiteView)\n'
        '        assertEquals(SettingsNavigator.SITE_VIEW_DESKTOP_ANDROID_OPTION, row<Row.Choice>(Key.SITE_VIEW).selected)\n'
        '        navigator.choose(Key.SITE_VIEW, SettingsNavigator.SITE_VIEW_DESKTOP_OPTION)\n'
        '        assertEquals(SiteView.DESKTOP, store.defaultSiteView)\n    }\n\n    @Test\n    fun userAgentFollowsTheSiteViewUntilChosen()'))
    config=test/'ConfigTest.kt'
    config.write_text(once(config.read_text(),
        '        assertEquals(PointerMode.MOUSE, auto.pointerModeOf(SiteView.DESKTOP))',
        '        assertEquals(PointerMode.MOUSE, auto.pointerModeOf(SiteView.DESKTOP))\n'
        '        assertEquals(PointerMode.MOUSE, auto.pointerModeOf(SiteView.DESKTOP_ANDROID))\n'
        '        assertEquals(SiteView.MOBILE, SiteView.ofCode(0))\n'
        '        assertEquals(SiteView.DESKTOP, SiteView.ofCode(1))\n'
        '        assertEquals(SiteView.TABLET, SiteView.ofCode(2))\n'
        '        assertEquals(SiteView.DESKTOP_ANDROID, SiteView.ofCode(3))'))
