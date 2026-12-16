package com.fortegt.obd;
/** A cancelled/expired token must never activate a later attempt. Used on the activity UI thread. */
final class Generation {
    private int current;
    int next(){return ++current;}
    int current(){return current;}
    boolean active(int token){return token==current;}
}
