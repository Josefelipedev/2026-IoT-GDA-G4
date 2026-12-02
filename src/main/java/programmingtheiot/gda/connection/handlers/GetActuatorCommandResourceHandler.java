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

package programmingtheiot.gda.connection.handlers;

import java.util.logging.Logger;

import org.eclipse.californium.core.CoapResource;
import org.eclipse.californium.core.coap.CoAP.ResponseCode;
import org.eclipse.californium.core.coap.MediaTypeRegistry;
import org.eclipse.californium.core.server.resources.CoapExchange;

import programmingtheiot.common.IActuatorDataListener;
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.data.ActuatorData;
import programmingtheiot.data.DataUtil;

/**
 * Observable CoAP resource handler that gives the CDA the latest actuator
 * command (GET, as JSON). The DeviceDataManager sees it as an
 * IActuatorDataListener: each onActuatorDataUpdate() stores the new command
 * and notifies every client observing this resource.
 *
 */
public class GetActuatorCommandResourceHandler extends CoapResource implements IActuatorDataListener
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(GetActuatorCommandResourceHandler.class.getName());

	// params

	private ResourceNameEnum resourceName = null;

	// null until the first command arrives; guarded by 'this', because updates
	// come from the DeviceDataManager and GET requests from Californium's threads
	private ActuatorData actuatorData = null;

	// constructors

	/**
	 * Constructor.
	 *
	 * @param resourceName The resource this handler serves
	 * (e.g. CDA_ACTUATOR_CMD_RESOURCE).
	 */
	public GetActuatorCommandResourceHandler(ResourceNameEnum resourceName)
	{
		// the handler is the leaf of the resource tree, so its name is the
		// last segment of the resource name (e.g. 'ActuatorCmd')
		super(resourceName.getResourceType());

		this.resourceName = resourceName;

		// let clients register with OBSERVE (RFC 7641), and advertise it as
		// 'obs' in the discovery response (/.well-known/core)
		super.setObservable(true);
		super.getAttributes().setObservable();
	}

	// public methods

	@Override
	public void handleGET(CoapExchange context)
	{
		String       jsonData = "";
		ResponseCode code     = ResponseCode.NOT_ACCEPTABLE;

		context.accept();

		try {
			synchronized (this) {
				if (this.actuatorData != null) {
					jsonData = DataUtil.getInstance().actuatorDataToJson(this.actuatorData);
				}
			}

			code = ResponseCode.CONTENT;
		} catch (Exception e) {
			_Logger.warning("Failed to handle GET request. Message: " + e.getMessage());

			code = ResponseCode.INTERNAL_SERVER_ERROR;
		}

		// NOTE: before the first command the payload is empty, but the code is
		// still 2.05: an error code would cancel the client's observe relation
		if (jsonData.isEmpty()) {
			context.respond(code, jsonData);
		} else {
			context.respond(code, jsonData, MediaTypeRegistry.APPLICATION_JSON);
		}
	}

	@Override
	public boolean onActuatorDataUpdate(ActuatorData data)
	{
		if (data == null) {
			_Logger.warning("Actuator data is null. Ignoring update for " + this.resourceName);

			return false;
		}

		synchronized (this) {
			if (this.actuatorData == null) {
				this.actuatorData = new ActuatorData();
			}

			this.actuatorData.updateData(data);
		}

		// notify all observing clients: Californium re-runs handleGET() for each
		// one and sends the new command as a 2.05 notification
		super.changed();

		_Logger.fine(
			"Actuator data updated for URI: " + super.getURI() + ": Data value = " + data.getValue());

		return true;
	}

}
