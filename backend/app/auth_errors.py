class AccountStateError(Exception):
    """Account status and durable deletion state disagree."""


class DuplicateLoginStateError(Exception):
    """A retained login attempt already uses this state hash."""


class LoginAttemptExpiredError(Exception):
    """The login attempt or its handoff is unavailable or no longer valid."""


class InvalidPkceVerifierError(Exception):
    """The supplied PKCE verifier does not match the login attempt."""


class InvalidSessionError(Exception):
    """The bearer token does not identify a valid active session."""
