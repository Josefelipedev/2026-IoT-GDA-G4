/**
 * This class is part of the Programming the Internet of Things
 * project, and is available via the MIT License, which can be
 * found in the LICENSE file at the top level of this repository.
 *
 * You may find it more helpful to your design to adjust the
 * functionality, constants and interfaces (if there are any)
 * provided within in order to meet the needs of your specific
 * Programming the Internet of Things project.
 */

package programmingtheiot.gda.connection;

import java.util.logging.Level;
import java.util.logging.Logger;

import org.eclipse.californium.core.CoapServer;
import org.eclipse.californium.core.config.CoapConfig;
import org.eclipse.californium.core.network.Endpoint;
import org.eclipse.californium.core.network.interceptors.MessageTracer;
import org.eclipse.californium.core.server.resources.Resource;
import org.eclipse.californium.elements.config.Configuration;
import org.eclipse.californium.elements.config.UdpConfig;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.IDataMessageListener;

/**
 * CoAP server for the GDA, acting as an adapter to the Eclipse Californium
 * CoapServer.
 *
 */
public class CoapServerGateway
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(CoapServerGateway.class.getName());

	static {
		// NOTE: Californium 3.x needs the configuration definitions of each module
		// it uses registered before the first Configuration is created; otherwise
		// creating the server fails with a configuration error
		CoapConfig.register();
		UdpConfig.register();
	}

	// params

	private CoapServer coapServer = null;

	private IDataMessageListener dataMsgListener = null;

	private int port = ConfigConst.DEFAULT_COAP_PORT;


	// constructors

	/**
	 * Constructor.
	 *
	 * @param dataMsgListener The callback (usually the DeviceDataManager) that
	 * receives the data the CDA sends.
	 */
	public CoapServerGateway(IDataMessageListener dataMsgListener)
	{
		super();

		this.dataMsgListener = dataMsgListener;

		this.port =
			ConfigUtil.getInstance().getInteger(
				ConfigConst.COAP_GATEWAY_SERVICE, ConfigConst.PORT_KEY, ConfigConst.DEFAULT_COAP_PORT);

		initServer();
	}


	// public methods

	/**
	 * Sets the callback that receives the data the CDA sends.
	 *
	 * @param listener The listener to set. Ignored if null.
	 */
	public void setDataMessageListener(IDataMessageListener listener)
	{
		if (listener != null) {
			this.dataMsgListener = listener;
		}
	}

	public boolean startServer()
	{
		if (this.coapServer == null) {
			_Logger.warning("CoAP server START failed. Not yet initialized.");
			return false;
		}

		try {
			this.coapServer.start();

			_Logger.info("CoAP server started on UDP port " + this.port + ".");

			return true;
		} catch (Exception e) {
			// e.g. the port is already in use by another CoAP server
			_Logger.log(Level.SEVERE, "Failed to start CoAP server.", e);
		}

		return false;
	}

	public boolean stopServer()
	{
		if (this.coapServer == null) {
			_Logger.warning("CoAP server STOP failed. Not yet initialized.");
			return false;
		}

		try {
			// NOTE: stop() unbinds the port but keeps the resources, so the server
			// can be started again; destroy() would free everything for good
			this.coapServer.stop();

			_Logger.info("CoAP server stopped.");

			return true;
		} catch (Exception e) {
			_Logger.log(Level.SEVERE, "Failed to stop CoAP server.", e);
		}

		return false;
	}


	// private methods

	private void initServer()
	{
		try {
			// NOTE: listens on every interface (the CDA may run on another
			// host); 'host' in [Coap.GatewayService] is the address clients use.
			// The standard configuration is used without writing Californium3.properties
			this.coapServer = new CoapServer(Configuration.createStandardWithoutFile(), this.port);

			// log every CoAP message sent and received (via SLF4J)
			for (Endpoint endpoint : this.coapServer.getEndpoints()) {
				endpoint.addInterceptor(new MessageTracer());
			}
		} catch (Exception e) {
			_Logger.log(Level.SEVERE, "Failed to initialize CoAP server.", e);

			this.coapServer = null;
		}
	}
}
