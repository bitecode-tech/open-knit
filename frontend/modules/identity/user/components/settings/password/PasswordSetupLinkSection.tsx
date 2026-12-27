import {useState} from "react";
import UserService from "@identity/user/services/UserService.ts";
import {showToast} from "@common/components/blocks/ToastManager.tsx";
import {GenericButton} from "@common/components/blocks/GenericButton.tsx";

export function PasswordSetupLinkSection({email}: { email: string }) {
    const [isPending, setIsPending] = useState(false);
    const [isSent, setIsSent] = useState(false);

    const sendLink = async () => {
        setIsPending(true);
        try {
            await UserService.requestForgotPasswordLink(email);
            setIsSent(true);
            showToast("success", "Check your email for the link to set a password.");
        } catch {
            showToast("error", "Could not send the email. Please try again.");
        } finally {
            setIsPending(false);
        }
    };

    return (
        <div className="flex flex-col gap-4">
            <p className="text-gray-500">
                Your account has no password yet. You will be signed out after setting one.
            </p>
            <GenericButton className="w-full md:w-fit"
                           text="Email me a link to set a password"
                           isPending={isPending}
                           disabled={isPending || isSent}
                           onClick={sendLink}/>
        </div>
    );
}
