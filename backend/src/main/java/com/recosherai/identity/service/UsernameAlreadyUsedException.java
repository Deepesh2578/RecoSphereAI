package com.recosherai.identity.service;

public class UsernameAlreadyUsedException extends RuntimeException {

    public UsernameAlreadyUsedException() {
        super("That username is already taken");
    }
}
