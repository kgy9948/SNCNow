package com.namulabs.sncnow.server

import com.namulabs.sncnow.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpnpTest {
    @Test fun location() {
        val r = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=120\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\nLocation: http://192.168.0.1:1900/igd.xml\r\n\r\n"
        assertEquals("http://192.168.0.1:1900/igd.xml", Upnp.parseLocation(r))
        assertNull(Upnp.parseLocation("HTTP/1.1 200 OK\r\nST: x\r\n\r\n"))
    }

    @Test fun serviceRelativeAndPreference() {
        val xml = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:Layer3Forwarding:1</serviceType><controlURL>/l3f</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:WANPPPConnection:1</serviceType><controlURL>/ppp</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>ctl/IPConn</controlURL></service>
            </serviceList></device></root>"""
        val (ctl, st) = Upnp.parseService(xml, "http://192.168.0.1:5000/rootDesc.xml")!!
        assertEquals("http://192.168.0.1:5000/ctl/IPConn", ctl)
        assertEquals("urn:schemas-upnp-org:service:WANIPConnection:1", st)
    }

    @Test fun urlBase() {
        val xml = "<root><URLBase>http://10.0.0.1:49152/</URLBase><service><serviceType>urn:schemas-upnp-org:service:WANPPPConnection:1</serviceType><controlURL>/upnp/control/ppp</controlURL></service></root>"
        assertEquals("http://10.0.0.1:49152/upnp/control/ppp" to "urn:schemas-upnp-org:service:WANPPPConnection:1", Upnp.parseService(xml, "http://10.0.0.1:1780/desc.xml"))
        assertNull(Upnp.parseService("<root><service><serviceType>x</serviceType><controlURL>/a</controlURL></service></root>", "http://h/"))
    }

    @Test fun soap() {
        val b = Upnp.soapBody("urn:schemas-upnp-org:service:WANIPConnection:1", "AddPortMapping", listOf("NewExternalPort" to "8080", "NewPortMappingDescription" to "A&B"))
        assertTrue(b.contains("<u:AddPortMapping xmlns:u=\"urn:schemas-upnp-org:service:WANIPConnection:1\"><NewExternalPort>8080</NewExternalPort><NewPortMappingDescription>A&amp;B</NewPortMappingDescription></u:AddPortMapping>"))
        val err = "<s:Envelope><s:Body><s:Fault><detail><UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>725</errorCode><errorDescription>OnlyPermanentLeasesSupported</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"
        assertEquals(725 to "OnlyPermanentLeasesSupported", Upnp.parseSoapError(err))
        assertEquals("203.0.113.7", Upnp.tag("<u:GetExternalIPAddressResponse><NewExternalIPAddress>203.0.113.7</NewExternalIPAddress></u:GetExternalIPAddressResponse>", "NewExternalIPAddress"))
    }
}
