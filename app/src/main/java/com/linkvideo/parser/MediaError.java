package com.linkvideo.parser;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

final class MediaError extends IOException {
    private static final long serialVersionUID = 1L;
    enum Code { UNKNOWN, NETWORK, VERIFY, UNAVAILABLE, CHANGED, STORAGE, BAD_LINK, INCOMPLETE, TOO_LARGE,
        RESUME_UNSUPPORTED, RESUME_CHANGED, RESUME_RANGE, RESUME_METADATA, RESUME_TRACK, RESUME_VALIDATOR, RESUME_OVERLAP,
        // Required to deserialize task records written by v0.36 before this revision.
        QUALITY_CHANGED, QUALITY_UNCONFIRMED }

    final Code code;

    MediaError(Code code, String detail) {
        this(code, detail, null);
    }

    MediaError(Code code, String detail, Throwable cause) {
        super(detail, cause);
        this.code = code;
    }

    static Code codeOf(Throwable error) {
        if (error instanceof ParseFailure) return codeOf(error.getCause());
        if (error instanceof MediaError) return ((MediaError) error).code;
        if (error instanceof MediaTransfer.Verification) return Code.VERIFY;
        if (error instanceof ResumeFile.Restart) return ((ResumeFile.Restart) error).code;
        if (error instanceof EOFException) return Code.INCOMPLETE;
        if (error instanceof SecurityException) return Code.STORAGE;
        if (error instanceof IllegalArgumentException) return Code.BAD_LINK;
        if (error instanceof SocketException || error instanceof SocketTimeoutException
                || error instanceof UnknownHostException || error instanceof javax.net.ssl.SSLException) return Code.NETWORK;
        if (error instanceof HttpFetcher.Failure || error instanceof MediaTransfer.HttpFailure) {
            int status = error instanceof HttpFetcher.Failure
                    ? ((HttpFetcher.Failure) error).statusCode : ((MediaTransfer.HttpFailure) error).code;
            if (status == 401 || status == 403 || status == 404 || status == 410) return Code.UNAVAILABLE;
            return Code.NETWORK;
        }
        return Code.UNKNOWN;
    }
}
