package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test
class BridgeGeneratedPreviewUiPolicyTest {
    private val p=BridgeGeneratedPreviewUiPolicy
    private val ready=BridgeGeneratedPreviewUiPolicy.Surface(true,false,false,false,false,false,false,true)
    @Test fun knownHarmlessInputNeverNavigatesForeground() {
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.FOREGROUND,p.route(ready))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BACKGROUND,p.route(ready.copy(ordinaryChrome=true,readerReady=false)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BACKGROUND,p.route(ready.copy(ordinaryChrome=true,addressEditing=true,imeVisible=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BACKGROUND,p.route(ready.copy(ownedHome=true,imeVisible=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BACKGROUND,p.route(ready.copy(ownedHome=true,ownedHomeInteraction=true)))
    }
    @Test fun protectedUnknownAndOrdinaryWebImeFailClosed() {
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BLOCKED,p.route(ready.copy(protectedUi=true,ordinaryChrome=true,ownedHome=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BLOCKED,p.route(ready.copy(foreground=false,ownedHome=true,imeVisible=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BLOCKED,p.route(ready.copy(imeVisible=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BLOCKED,p.route(ready.copy(addressEditing=true)))
        assertEquals(BridgeGeneratedPreviewUiPolicy.Route.BLOCKED,p.route(ready.copy(readerReady=false)))
    }
}
