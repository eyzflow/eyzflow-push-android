package com.eyzflow.push

/** Everything that can go wrong in EYZFlow push. Messages never contain tokens. */
public sealed class EYZFlowPushException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** [EYZFlowPush.init] was not called. */
    public class NotInitialized : EYZFlowPushException("EYZFlowPush.init was not called")

    /** The access token provider returned no token, so nothing was sent. Push is for signed-in viewers only. */
    public class NotSignedIn : EYZFlowPushException("No viewer is signed in")

    /** The API refused the access token (401). Sign the viewer in again; the library does not retry. */
    public class Unauthorized(public val code: String?) : EYZFlowPushException("The access token was refused")

    /**
     * The API answered with an error. [code] is the API's own code when it sent one, for example
     * `push_not_configured`, `token_required` or `no_push_token`.
     */
    public class Api(public val status: Int, public val code: String?, message: String) :
        EYZFlowPushException("HTTP $status${if (code != null) " $code" else ""}: $message")

    /** The request did not reach the API, or the answer could not be read. */
    public class Network(cause: Throwable) :
        EYZFlowPushException("The EYZFlow API could not be reached: ${cause.javaClass.simpleName}", cause)

    /** Firebase could not give a registration token (no google-services.json, no Google Play services, offline). */
    public class Firebase(cause: Throwable) :
        EYZFlowPushException("Firebase gave no registration token: ${cause.javaClass.simpleName}", cause)

    /**
     * Something else failed: the app's access token provider threw, or a value could not be sent as a header (a line
     * break or a non-ASCII character in the access token or device id). [cause] holds the original error. The message
     * names only its type, so it never echoes a token.
     */
    public class Unexpected(cause: Throwable) :
        EYZFlowPushException("Unexpected error: ${cause.javaClass.simpleName}", cause)
}
