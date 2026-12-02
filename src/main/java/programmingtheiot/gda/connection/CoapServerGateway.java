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

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.eclipse.californium.core.CoapResource;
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
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.gda.connection.handlers.GetActuatorCommandResourceHandler;
import programmingtheiot.gda.connection.handlers.UpdateSystemPerformanceResourceHandler;
import programmingtheiot.gda.connection.handlers.UpdateTelemetryResourceHandler;

/**
 * CoAP server for the GDA, acting as an adapter to the Eclipse Californium
 * CoapServer. It hosts the resources the CDA uses under PIOT/ConstrainedDevice:
 * PUT of SensorMsg and SystemPerfMsg, and GET/OBSERVE of ActuatorCmd.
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

	private GetActuatorCommandResourceHandler      getActuatorCmdHandler  = null;
	private UpdateTelemetryResourceHandler         updateTelemetryHandler = null;
	private UpdateSystemPerformanceResourceHandler updateSysPerfHandler   = null;


	// constructors

	/**
	 * Constructor.
	 *
	 * @param dataMsgListener The callback (usually the DeviceDataManager) that
	 * receives the data the CDA sends, and that is given the actuator command
	 * handler so it can push commands to the CDA.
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
	 * Adds a resource handler to the server, creating its parent resources
	 * (e.g. 'PIOT' and 'ConstrainedDevice') if they do not exist yet.
	 *
	 * @param resourceType The name of the resource, split by '/' into the tree.
	 * @param endName An optional extra level appended to the name; ignored if
	 * null or blank. Clients must know it too, or the resource is not found.
	 * @param resource The handler to place at the end of the chain.
	 */
	public void addResource(ResourceNameEnum resourceType, String endName, Resource resource)
	{
		if (this.coapServer == null) {
			_Logger.warning("CoAP server is not initialized. Ignoring resource: " + resourceType);
			return;
		}

		if (resourceType != null && resource != null) {
			createAndAddResourceChain(resourceType, endName, resource);
		} else {
			_Logger.warning("Resource name or handler is null. Ignoring.");
		}
	}

	/**
	 * Checks if the server hosts a resource with the given full name.
	 *
	 * @param name The full resource name (e.g. 'PIOT/ConstrainedDevice/SensorMsg'),
	 * with or without a leading '/'.
	 * @return boolean True if every level of the name exists in the resource tree.
	 */
	public boolean hasResource(String name)
	{
		if (this.coapServer == null || name == null || name.isBlank()) {
			return false;
		}

		Resource resource = this.coapServer.getRoot();

		for (String segment : name.split("/")) {
			if (segment.isEmpty()) {
				continue;
			}

			resource = resource.getChild(segment);

			if (resource == null) {
				return false;
			}
		}

		return true;
	}

	/**
	 * Sets the callback that receives the data the CDA sends, and hands it
	 * the actuator command handler.
	 *
	 * @param listener The listener to set. Ignored if null.
	 */
	public void setDataMessageListener(IDataMessageListener listener)
	{
		if (listener != null) {
			this.dataMsgListener = listener;

			// the handlers already exist, so they need the new listener too
			registerDataMessageListener();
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

	/**
	 * Builds the resource tree for the given name: walks it from the server's
	 * root, reuses every parent that already exists, creates the missing ones
	 * as plain CoapResource nodes, and adds the handler as the leaf.
	 *
	 * e.g. PIOT -> ConstrainedDevice -> SensorMsg (UpdateTelemetryResourceHandler)
	 *
	 */
	private void createAndAddResourceChain(ResourceNameEnum resourceType, String endName, Resource resource)
	{
		List<String> names = resourceType.getResourceNameChain();

		if (endName != null && ! endName.isBlank()) {
			names.add(endName.trim());
		}

		String fullName = String.join("/", names);

		_Logger.info("Adding server resource handler chain: " + fullName);

		Resource parent    = this.coapServer.getRoot();
		int      lastIndex = names.size() - 1;

		for (int i = 0; i < lastIndex; i++) {
			Resource child = parent.getChild(names.get(i));

			if (child == null) {
				child = new CoapResource(names.get(i));
				parent.add(child);
			}

			parent = child;
		}

		// the leaf's name must match the last level of the name; otherwise
		// a request for the full path ends in 4.04 (Not Found)
		resource.setName(names.get(lastIndex));

		if (parent.getChild(resource.getName()) != null) {
			_Logger.warning("Replacing existing resource handler: " + fullName);
		}

		parent.add(resource);
	}

	/**
	 * Creates the resource handlers the CDA needs and adds them to the server.
	 *
	 */
	private void initDefaultResources()
	{
		this.getActuatorCmdHandler =
			new GetActuatorCommandResourceHandler(ResourceNameEnum.CDA_ACTUATOR_CMD_RESOURCE);

		this.updateTelemetryHandler =
			new UpdateTelemetryResourceHandler(ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE);

		this.updateSysPerfHandler =
			new UpdateSystemPerformanceResourceHandler(ResourceNameEnum.CDA_SYSTEM_PERF_MSG_RESOURCE);

		registerDataMessageListener();

		addResource(ResourceNameEnum.CDA_ACTUATOR_CMD_RESOURCE, null, this.getActuatorCmdHandler);
		addResource(ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE, null, this.updateTelemetryHandler);
		addResource(ResourceNameEnum.CDA_SYSTEM_PERF_MSG_RESOURCE, null, this.updateSysPerfHandler);
	}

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

			initDefaultResources();
		} catch (Exception e) {
			_Logger.log(Level.SEVERE, "Failed to initialize CoAP server.", e);

			this.coapServer = null;
		}
	}

	/**
	 * Gives the current listener to the update handlers, and registers the
	 * actuator command handler with it (so the DeviceDataManager can send
	 * commands to the CDA through this resource).
	 *
	 */
	private void registerDataMessageListener()
	{
		if (this.dataMsgListener == null || this.getActuatorCmdHandler == null) {
			return;
		}

		this.updateTelemetryHandler.setDataMessageListener(this.dataMsgListener);
		this.updateSysPerfHandler.setDataMessageListener(this.dataMsgListener);

		this.dataMsgListener.setActuatorDataListener(
			ResourceNameEnum.CDA_ACTUATOR_CMD_RESOURCE.getResourceName(), this.getActuatorCmdHandler);
	}
}
