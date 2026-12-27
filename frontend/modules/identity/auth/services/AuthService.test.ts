import axios, {AxiosError, AxiosHeaders, AxiosResponse, InternalAxiosRequestConfig} from "axios";
import {beforeEach, describe, expect, it, vi} from "vitest";
import AuthClient from "@identity/auth/clients/http/AuthClient.ts";
import AuthService from "@identity/auth/services/AuthService.ts";
import {User} from "@identity/user/types/model/User.ts";

vi.mock("@identity/auth/clients/http/AuthClient.ts", () => ({
    default: {
        login: vi.fn(),
        logout: vi.fn(),
        refreshAccessToken: vi.fn(),
    },
}));

const user: User = {
    uuid: "user-uuid",
    email: "user@example.com",
    roles: [],
    emailConfirmed: true,
    createdDate: "2026-01-01T00:00:00Z",
    emptyPassword: false,
};

const createAccessToken = (sessionId: number) => {
    const expiresAt = Math.floor(Date.now() / 1000) + 3600;
    const encodedParts = [{alg: "none"}, {exp: expiresAt, sid: sessionId}]
        .map((part) => Buffer.from(JSON.stringify(part)).toString("base64url"));
    return [...encodedParts, "signature"].join(".");
};

const oldToken = createAccessToken(1);
const newToken = createAccessToken(2);

const createClient = (statuses: number[]) => {
    const sentAuthorizations: unknown[] = [];
    const adapter = async (config: InternalAxiosRequestConfig): Promise<AxiosResponse> => {
        sentAuthorizations.push(config.headers.Authorization);
        const status = statuses[Math.min(sentAuthorizations.length, statuses.length) - 1];
        const response: AxiosResponse = {data: {}, status, statusText: String(status), headers: {}, config};
        if (status >= 400) {
            throw new AxiosError("Request failed", AxiosError.ERR_BAD_REQUEST, config, null, response);
        }
        return response;
    };
    const client = AuthService.addAuthorizationInterceptor(axios.create({adapter}));
    return {client, sentAuthorizations};
};

describe("AuthService response interceptor", () => {
    beforeEach(async () => {
        vi.resetAllMocks();
        vi.mocked(AuthClient.login).mockResolvedValue({accessToken: oldToken, user});
        await AuthService.login(user.email, "password", false);
    });

    it("replays the request with the new token after a successful refresh", async () => {
        vi.mocked(AuthClient.refreshAccessToken).mockResolvedValue({accessToken: newToken, user});
        const {client, sentAuthorizations} = createClient([401, 200]);

        const response = await client.get("/resource");

        expect(response.status).toBe(200);
        expect(sentAuthorizations).toEqual([`Bearer ${oldToken}`, `Bearer ${newToken}`]);
        expect(AuthClient.refreshAccessToken).toHaveBeenCalledTimes(1);
    });

    it("ends the session when the refresh is refused", async () => {
        vi.spyOn(console, "error").mockImplementation(() => {
        });
        const config = {headers: new AxiosHeaders()};
        const refusal = new AxiosError("Request failed", AxiosError.ERR_BAD_REQUEST, config, null,
            {data: {}, status: 401, statusText: "401", headers: {}, config});
        vi.mocked(AuthClient.refreshAccessToken).mockRejectedValue(refusal);
        const listener = vi.fn();
        const unsubscribe = AuthService.onSessionEnded(listener);
        const {client, sentAuthorizations} = createClient([401]);

        await expect(client.get("/resource")).rejects.toMatchObject({response: {status: 401}});

        expect(AuthService.isLoggedIn).toBe(false);
        expect(listener).toHaveBeenCalledTimes(1);
        expect(sentAuthorizations).toHaveLength(1);
        expect(AuthClient.logout).not.toHaveBeenCalled();
        unsubscribe();
    });

    it("keeps the session when the refresh fails temporarily", async () => {
        vi.spyOn(console, "error").mockImplementation(() => {
        });
        vi.mocked(AuthClient.refreshAccessToken)
            .mockRejectedValue(new AxiosError("Network Error", AxiosError.ERR_NETWORK));
        const listener = vi.fn();
        const unsubscribe = AuthService.onSessionEnded(listener);
        const {client, sentAuthorizations} = createClient([401]);

        await expect(client.get("/resource")).rejects.toMatchObject({response: {status: 401}});

        expect(AuthService.isLoggedIn).toBe(true);
        expect(listener).not.toHaveBeenCalled();
        expect(sentAuthorizations).toHaveLength(1);
        unsubscribe();
    });

    it("rejects a repeated 401 without looping", async () => {
        vi.mocked(AuthClient.refreshAccessToken).mockResolvedValue({accessToken: newToken, user});
        const {client, sentAuthorizations} = createClient([401]);

        await expect(client.get("/resource")).rejects.toMatchObject({response: {status: 401}});

        expect(sentAuthorizations).toHaveLength(2);
        expect(AuthClient.refreshAccessToken).toHaveBeenCalledTimes(1);
    });
});
