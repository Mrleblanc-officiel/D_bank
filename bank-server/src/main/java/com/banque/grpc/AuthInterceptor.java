package com.banque.grpc;

import com.banque.auth.SessionStore;
import com.banque.auth.User;
import io.grpc.*;

import java.util.Optional;

/**
 * INTERCEPTEUR : s'exécute avant CHAQUE appel gRPC (comme un middleware Django).
 * Règle : tout appel doit porter l'en-tête "authorization: Bearer <jeton>" valide, sauf Login.
 * Sécurité par défaut : si on ajoute un nouveau RPC demain, il est protégé sans qu'on y pense.
 */
public class AuthInterceptor implements ServerInterceptor {

    /** L'utilisateur connecté, lisible par les services avec CURRENT_USER.get() (utile à l'étape 4c). */
    public static final Context.Key<User> CURRENT_USER = Context.key("current-user");

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final SessionStore sessions;

    public AuthInterceptor(SessionStore sessions) { this.sessions = sessions; }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {

        // Login est la seule porte ouverte : on ne peut pas avoir de jeton avant de se connecter.
        if (call.getMethodDescriptor().getFullMethodName()
                .equals(BankServiceGrpc.getLoginMethod().getFullMethodName())) {
            return next.startCall(call, headers);
        }

        String header = headers.get(AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            return reject(call, "Jeton manquant");
        }
        Optional<User> user = sessions.validate(header.substring("Bearer ".length()));
        if (user.isEmpty()) {
            return reject(call, "Jeton invalide ou expiré");
        }
        // On attache l'utilisateur au contexte de l'appel, puis on laisse l'appel continuer.
        Context context = Context.current().withValue(CURRENT_USER, user.get());
        return Contexts.interceptCall(context, call, headers, next);
    }

    private static <ReqT, RespT> ServerCall.Listener<ReqT> reject(ServerCall<ReqT, RespT> call, String message) {
        call.close(Status.UNAUTHENTICATED.withDescription(message), new Metadata());
        return new ServerCall.Listener<>() {}; // écouteur vide : l'appel est terminé, on ignore la suite
    }
}
