import AuthClient from "@identity/auth/clients/http/AuthClient.ts";
import {jwtDecode} from "jwt-decode";
import axios, {AxiosInstance, CreateAxiosDefaults, InternalAxiosRequestConfig} from "axios";
import {SignInState} from "@identity/auth/types/enums/SignInState.ts";
import {configureAxios} from "@common/config/AxiosConfig.ts";
import {MfaMethod} from "@identity/user/types/model/MfaMethod.ts";
import {User} from "@identity/user/types/model/User.ts";

interface RetryableRequestConfig extends InternalAxiosRequestConfig {
    retriedAfterUnauthorized?: boolean;
}

class AuthService {
    private user: User | null = null;
    private accessToken: string | null = null;
    private accessTokenExpDate: Date | null = null;
    private readonly sessionEndedListeners = new Set<() => void>();

    get isLoggedIn(): boolean {
        return this.user !== null && this.accessToken !== null && this.accessTokenExpDate !== null;
    }

    getUser(): User | null {
        return this.user;
    }

    public async login(username: string, password: string, rememberDevice: boolean, mfaCode?: string): Promise<SignInState> {
        try {
            const resp = await AuthClient.login({username, password, rememberDevice, mfaCode});
            if (!resp.accessToken) {
                if (resp.emailVerificationRequired) {
                    return SignInState.EMAIL_VALIDATION_REQUIRED;
                } else if (resp.mfaRequired) {
                    if (resp.mfaMethod === MfaMethod.QR_CODE) {
                        return SignInState.MFA_REQUIRED_APP;
                    } else if (resp.mfaMethod === MfaMethod.EMAIL) {
                        return SignInState.MFA_REQUIRED_EMAIL;
                    } else {
                        throw new Error("Unhandled MFA method")
                    }
                }
                throw new Error("Unhandled login response")
            }
            this.user = resp.user ?? null;
            this.accessToken = resp.accessToken;
            this.setAccessTokenExpTime();
            return SignInState.SUCCESS;
        } catch (error) {
            if (axios.isAxiosError(error)) {
                if (error.response?.status === 401) {
                    return SignInState.INVALID_LOGIN_DETAILS
                }
            }
            throw error;
        }
    }

    public async refreshAccessToken(): Promise<boolean> {
        const accessTokenAtStart = this.accessToken;
        try {
            const resp = await AuthClient.refreshAccessToken();
            this.accessToken = resp.accessToken;
            this.user = resp.user;
            this.setAccessTokenExpTime();
            return true;
        } catch (error) {
            console.error('Token refresh failed:', error);
            const refused = axios.isAxiosError(error) && (error.response?.status === 401 || error.response?.status === 404);
            // A newer token stored while this refresh was running keeps the session alive.
            if (refused && this.accessToken === accessTokenAtStart) {
                this.clearSession();
                this.sessionEndedListeners.forEach((listener) => listener());
            }
            return false;
        }
    }

    public createAuthenticatedClientInstance(config: CreateAxiosDefaults, endpoint: string) {
        const axiosInstance = axios.create({...config, baseURL: config.baseURL + endpoint});
        return this.addAuthorizationInterceptor(axiosInstance);
    }

    public onSessionEnded(listener: () => void): () => void {
        this.sessionEndedListeners.add(listener);
        return () => {
            this.sessionEndedListeners.delete(listener);
        };
    }

    public addAuthorizationInterceptor(axiosInstance: AxiosInstance) {
        axiosInstance.interceptors.request.use(async (config) => {
            if (this.accessToken && this.accessTokenExpDate) {
                const currentTime = Date.now();
                if (this.accessTokenExpDate.getTime() - currentTime >= 10 * 1000) {
                    config.headers.Authorization = `Bearer ${this.accessToken}`;
                    return config;
                }
            }
            await this.refreshAccessToken();
            if (this.accessToken) {
                config.headers.Authorization = `Bearer ${this.accessToken}`;
            }
            return config;
        })
        axiosInstance.interceptors.response.use(undefined, async (error: unknown) => {
            if (!axios.isAxiosError(error) || error.response?.status !== 401 || !error.config) {
                throw error;
            }
            const config: RetryableRequestConfig = error.config;
            if (config.retriedAfterUnauthorized) {
                throw error;
            }
            if (await this.refreshAccessToken()) {
                config.retriedAfterUnauthorized = true;
                return axiosInstance.request(config);
            }
            throw error;
        })
        return configureAxios(axiosInstance);
    }

    private clearSession() {
        this.user = null;
        this.accessToken = null;
        this.accessTokenExpDate = null;
    }

    private setAccessTokenExpTime() {
        if (!this.accessToken) {
            throw new Error("AuthService: Access token cannot be null");
        }
        const decoded = jwtDecode(this.accessToken)
        if (!decoded.exp) {
            throw new Error("Token expired without exp!!!");
        }
        this.accessTokenExpDate = new Date(decoded.exp * 1000);
    }

    public async logout(): Promise<void> {
        return AuthClient.logout()
            .then(() => this.clearSession())
    }
}

export default new AuthService();
