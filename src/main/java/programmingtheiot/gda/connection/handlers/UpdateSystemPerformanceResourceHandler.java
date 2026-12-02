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
import org.eclipse.californium.core.server.resources.CoapExchange;

import programmingtheiot.common.IDataMessageListener;
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.data.DataUtil;
import programmingtheiot.data.SystemPerformanceData;

/**
 * CoAP resource handler that receives SystemPerformanceData updates
 * (PUT, as JSON) from the CDA and passes them to the IDataMessageListener
 * (the DeviceDataManager).
 *
 */
public class UpdateSystemPerformanceResourceHandler extends CoapResource
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(UpdateSystemPerformanceResourceHandler.class.getName());

	// params

	private ResourceNameEnum     resourceName    = null;
	private IDataMessageListener dataMsgListener = null;

	// constructors

	/**
	 * Constructor.
	 *
	 * @param resourceName The resource this handler serves. It is kept so the
	 * listener can route the data (e.g. CDA_SYSTEM_PERF_MSG_RESOURCE).
	 */
	public UpdateSystemPerformanceResourceHandler(ResourceNameEnum resourceName)
	{
		this(resourceName, null);
	}

	/**
	 * Constructor.
	 *
	 * @param resourceName The resource this handler serves. It is kept so the
	 * listener can route the data (e.g. CDA_SYSTEM_PERF_MSG_RESOURCE).
	 * @param listener The callback that receives each SystemPerformanceData update.
	 */
	public UpdateSystemPerformanceResourceHandler(ResourceNameEnum resourceName, IDataMessageListener listener)
	{
		// the handler is the leaf of the resource tree, so its name is the
		// last segment of the resource name (e.g. 'SystemPerfMsg')
		super(resourceName.getResourceType());

		this.resourceName    = resourceName;
		this.dataMsgListener = listener;
	}

	// public methods

	@Override
	public void handlePUT(CoapExchange context)
	{
		ResponseCode code = ResponseCode.NOT_ACCEPTABLE;

		// NOTE: for a CON request, accept() sends the empty ACK right away,
		// so the client stops retransmitting while the payload is processed
		context.accept();

		if (this.dataMsgListener != null) {
			try {
				String jsonData = context.getRequestText();

				SystemPerformanceData sysPerfData =
					DataUtil.getInstance().jsonToSystemPerformanceData(jsonData);

				if (sysPerfData == null) {
					throw new IllegalArgumentException("Payload is empty.");
				}

				// NOTE: PUT must be idempotent. A retransmitted request (same MID) is
				// already dropped by Californium's deduplicator; a new request with
				// the same data is passed on, and the listener decides what to keep
				if (this.dataMsgListener.handleSystemPerformanceMessage(this.resourceName, sysPerfData)) {
					code = ResponseCode.CHANGED;
				}
			} catch (Exception e) {
				_Logger.warning("Failed to handle PUT request. Message: " + e.getMessage());

				code = ResponseCode.BAD_REQUEST;
			}
		} else {
			_Logger.info("No callback listener for request. Ignoring PUT.");

			code = ResponseCode.CONTINUE;
		}

		String msg = "Update system perf data request handled: " + super.getName();

		context.respond(code, msg);
	}

	/**
	 * Sets the callback that receives each SystemPerformanceData update.
	 *
	 * @param listener The listener to set. Ignored if null.
	 */
	public void setDataMessageListener(IDataMessageListener listener)
	{
		if (listener != null) {
			this.dataMsgListener = listener;
		}
	}

}
