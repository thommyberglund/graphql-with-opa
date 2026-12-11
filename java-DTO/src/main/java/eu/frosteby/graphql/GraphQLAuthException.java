package eu.frosteby.graphql;

public class GraphQLAuthException extends RuntimeException {

    public GraphQLAuthException(String message) {
        super(message);
    }

    public GraphQLAuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
